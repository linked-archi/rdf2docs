package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.MetamodelFolders
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.slf4j.LoggerFactory
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Draws views, each for every presentation context asked for: la-gram's renderer, or a test's stand-in. */
fun interface ViewDrawer {
    /** Returns the drawings of each view, by the view's IRI: one for each of [contexts]. A page opens with the first. */
    fun draw(views: List<ViewToDraw>, contexts: List<String?>): Map<String, List<LaGramRenderer.Drawing>>
}

/**
 * A view to draw. [layers] are its annotation layers, by IRI, the one drawn on top first. [shown] are the numbers in
 * that list of the layers that are shown when the view's page opens. A view that holds nothing but annotations opens
 * with all of them.
 */
data class ViewToDraw(val iri: String, val layers: List<String> = emptyList(), val shown: List<Int> = emptyList())

/**
 * The site's views drawn by la-gram's renderer, `@linked.archi/la-gram-canvas`, so that a published view looks as
 * la-gram draws it. The renderer is a page, `lagram/` in the jar (built by `scripts/la-gram-renderer/build.sh`), run
 * in headless Chrome: this serves it on 127.0.0.1 with the model file, the kernel's assets and the notation of the
 * languages the kernel does not bundle, opens it, and takes back each view's drawing for each context. Nothing is
 * fetched from elsewhere, unless a model uses a language neither the kernel nor rdf2docs has.
 *
 * The metamodels given with `--metamodels` ([folders]) are served too, under `metamodels/{folder number}/`, and the
 * page reads them as la-gram reads a folder uploaded to it. A drawing names an image of a folder as
 * `la-gram-asset:{folder number}/{path}`, which [forPage] turns into a link to the site's copy.
 */
class LaGramRenderer(
    private val chrome: String,
    input: File,
    private val language: String = "en",
    private val timeoutMinutes: Long = 30,
    private val folders: MetamodelFolders = MetamodelFolders.NONE,
) : ViewDrawer {
    private val log = LoggerFactory.getLogger(LaGramRenderer::class.java)
    private val model = ModelFile(input)

    /**
     * A view drawn for one presentation context (`null`: each language's own notation), and the shapes and lines drawn.
     * The drawing holds every annotation layer of the view, marked as `scripts/la-gram-renderer/layers.ts` describes.
     *
     * [opened] is la-gram's own drawing of the view as its page opens, without marks and without what is hidden. It is
     * null for a view without layers, and for every context but the first.
     */
    data class Drawing(val context: String?, val svg: String, val drawn: Set<String>, val opened: String? = null)

    override fun draw(views: List<ViewToDraw>, contexts: List<String?>): Map<String, List<Drawing>> {
        if (views.isEmpty()) return emptyMap()
        val drawings = Received()
        val done = CompletableFuture<String>()
        val heard = AtomicLong(System.currentTimeMillis())
        val lastProgress = AtomicReference("none")
        val job = buildString {
            // The page tells the model's format from the extension of this name.
            append("{\"model\":\"model\",\"name\":").append(SiteAssets.js("model.${model.format.defaultFileExtension}"))
            append(",\"language\":").append(SiteAssets.js(language))
            append(",\"views\":[").append(views.joinToString(",") { view ->
                "{\"iri\":${SiteAssets.js(view.iri)}" +
                    ",\"layers\":[" + view.layers.joinToString(",") { SiteAssets.js(it) } + "]" +
                    ",\"shown\":[" + view.shown.joinToString(",") + "]}"
            }).append(']')
            append(",\"contexts\":[").append(contexts.joinToString(",") { it?.let(SiteAssets::js) ?: "null" }).append(']')
            append(",\"pack\":[").append(packFiles().joinToString(",") { SiteAssets.js(it) }).append(']')
            append(",\"metamodels\":[").append(folders.folders.joinToString(",") { folder ->
                "{\"folder\":${folder.number}" +
                    ",\"documents\":[" + folder.documents.joinToString(",") { SiteAssets.js(it.path) } + "]" +
                    ",\"images\":[" + folder.images.joinToString(",") { SiteAssets.js(it) } + "]" +
                    ",\"claimed\":[" + folder.claimed.joinToString(",") { SiteAssets.js(it) } + "]}"
            }).append("]}")
        }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            heard.set(System.currentTimeMillis())
            try {
                if (exchange.requestMethod == "POST" && exchange.requestURI.path == "/progress") {
                    val message = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
                    lastProgress.set(message)
                    log.info("la-gram's renderer: {}", message)
                    exchange.sendResponseHeaders(204, -1)
                } else {
                    serve(exchange, job, drawings, done)
                }
            } catch (e: Exception) {
                log.debug("la-gram's renderer: {} failed", exchange.requestURI, e)
                runCatching { exchange.sendResponseHeaders(500, -1) }
            } finally {
                exchange.close()
            }
        }
        server.start()
        val browser = Browser()
        val url = "http://127.0.0.1:${server.address.port}/index.html"
        val chromeLog = File(browser.profile, "chrome.log")
        // Chrome will not run as root inside its sandbox, as a container's user often is.
        var sandboxed = System.getProperty("user.name") != "root"
        fun launch() {
            val args = mutableListOf(
                chrome, "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--disable-extensions",
                "--disable-background-networking", "--user-data-dir=${File(browser.profile, if (sandboxed) "user" else "user-unsandboxed").absolutePath}",
                // What the page writes to its console, and why a page crashed, for the error when the renderer stops.
                "--enable-logging=stderr",
                // A container's /dev/shm is too small for Chrome's shared memory.
                "--disable-dev-shm-usage",
            )
            if (!sandboxed) args.add("--no-sandbox")
            args.add(url)
            browser.start(ProcessBuilder(args).redirectErrorStream(true).redirectOutput(chromeLog))
        }
        log.info("Drawing {} views with la-gram's renderer, in {}", views.size, chrome)
        try {
            launch()
            val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(timeoutMinutes)
            var errors: String? = null
            while (errors == null) {
                try {
                    errors = done.get(1, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    // Where Chrome has no sandbox to run in — a container run as a user other than root, whose
                    // seccomp profile refuses it the user namespaces it needs — it runs without one. The page is
                    // rdf2docs' own, served on 127.0.0.1 with the model.
                    if (!browser.process.isAlive && sandboxed && NO_SANDBOX in runCatching { chromeLog.readText() }.getOrDefault("")) {
                        log.info("Chrome has no sandbox here: la-gram's renderer runs it without one")
                        sandboxed = false
                        heard.set(System.currentTimeMillis())
                        launch()
                        continue
                    }
                    // A page that crashed leaves Chrome running: one silent for long has stopped.
                    val stopped = when {
                        !browser.process.isAlive -> "Chrome stopped (exit ${browser.process.exitValue()})"
                        System.currentTimeMillis() - heard.get() > SILENCE_MS -> "the page has been silent for ${SILENCE_MS / 1000} s"
                        System.currentTimeMillis() > deadline -> "it did not finish in $timeoutMinutes minutes"
                        else -> null
                    }
                    // When rdf2docs itself is being stopped, it has ended Chrome, and there is no error to report.
                    if (stopped != null && !browser.ended) {
                        val tail = runCatching { chromeLog.readLines().takeLast(12).joinToString("\n") }.getOrDefault("")
                        error("la-gram's renderer stopped: $stopped; last heard: ${lastProgress.get()}\n$tail".trimEnd())
                    }
                }
            }
            errors.lines().filter { it.isNotBlank() }.forEach { log.warn("la-gram's renderer: {}", it) }
        } finally {
            browser.close()
            server.stop(0)
        }
        return drawings.byView
    }

    /**
     * The Chrome of one run, with a folder for its profile. [close] ends Chrome and deletes the folder.
     *
     * When rdf2docs itself is stopped, for example with Ctrl+C, `kill` or `timeout`, Java runs no `finally` block.
     * Chrome could then run on without rdf2docs, and its profile would stay. So a shutdown hook does what [close] does.
     * Java runs no hooks either when it is killed with `kill -9`.
     */
    private class Browser : AutoCloseable {
        val profile: File = Files.createTempDirectory("rdf2docs-chrome").toFile()

        /** Chrome as it was last started: a second time where it has no sandbox. */
        lateinit var process: Process
            private set

        /** Whether [close] or the hook has ended Chrome. From then on, [start] starts nothing. */
        @Volatile
        var ended = false
            private set

        private val hook = Thread(::end).also { Runtime.getRuntime().addShutdownHook(it) }

        @Synchronized
        fun start(command: ProcessBuilder) {
            if (!ended) process = command.start()
        }

        @Synchronized
        private fun end() {
            if (ended) return
            ended = true
            if (::process.isInitialized) {
                process.descendants().forEach { it.destroyForcibly() }
                // Chrome writes to its profile until it has ended.
                process.destroyForcibly().waitFor(2, TimeUnit.SECONDS)
            }
            profile.deleteRecursively()
        }

        override fun close() {
            end()
            // Java refuses this while it shuts down. The hook then runs, and finds that Chrome has ended.
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
        }
    }

    /** What the page has sent back: the drawings by view, and those of pages as they open whose view's drawing is to follow. */
    private class Received {
        val byView = ConcurrentHashMap<String, MutableList<Drawing>>()
        val opened = ConcurrentHashMap<String, String>()
    }

    private fun serve(exchange: HttpExchange, job: String, drawings: Received, done: CompletableFuture<String>) {
        val path = exchange.requestURI.path
        if (exchange.requestMethod == "POST") {
            val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            when (path) {
                "/opened" -> {
                    val view = query(exchange.requestURI.rawQuery)["view"] ?: return exchange.sendResponseHeaders(400, -1)
                    drawings.opened[view] = body
                }
                "/drawing" -> {
                    val query = query(exchange.requestURI.rawQuery)
                    val view = query["view"] ?: return exchange.sendResponseHeaders(400, -1)
                    val split = body.indexOf("\n\n")
                    val drawn = body.substring(0, maxOf(split, 0)).lines().filter { it.isNotBlank() }.toSet()
                    val svg = if (split < 0) body else body.substring(split + 2)
                    drawings.byView.computeIfAbsent(view) { java.util.Collections.synchronizedList(mutableListOf()) }
                        .add(Drawing(query["context"]?.takeIf { it.isNotEmpty() }, svg, drawn, drawings.opened.remove(view)))
                }
                "/done" -> done.complete(body)
                else -> return exchange.sendResponseHeaders(404, -1)
            }
            return exchange.sendResponseHeaders(204, -1)
        }
        val bytes: ByteArray? = when {
            // Only a file the job lists is served from a folder, so a name with two dots in it is served as well.
            path.startsWith("/metamodels/") -> folderFile(path.removePrefix("/metamodels/"))
            ".." in path -> null
            path == "/" || path == "/index.html" -> resource("/lagram/index.html")
            path == "/job.json" -> job.toByteArray()
            path == "/model" -> model.open().use { it.readAllBytes() }
            path.startsWith("/pack/") -> resource("/notation/" + path.removePrefix("/pack/"))
            else -> resource("/lagram$path")
        }
        if (bytes == null) return exchange.sendResponseHeaders(404, -1)
        exchange.responseHeaders.add("Content-Type", contentType(path))
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun resource(name: String): ByteArray? = LaGramRenderer::class.java.getResourceAsStream(name)?.use { it.readAllBytes() }

    /**
     * Returns a file of a `--metamodels` folder, asked for as `{folder number}/{path}`: one of the documents or images
     * listed in the job. Returns null for any other path, so that nothing else on disk is served.
     */
    private fun folderFile(numbered: String): ByteArray? {
        val folder = folders.folders.firstOrNull { it.number.toString() == numbered.substringBefore('/') } ?: return null
        val path = numbered.substringAfter('/', "")
        if (path !in folder.images && folder.documents.none { it.path == path }) return null
        return MetamodelFolders.fileIn(folder, path)?.readBytes()
    }

    /**
     * rdf2docs' notation files of the languages the kernel does not bundle: the kernel's own core, ArchiMate and Basic
     * come first, at the versions la-gram draws with.
     */
    private fun packFiles(): List<String> {
        val listed = resource("/notation/packs.txt")?.toString(Charsets.UTF_8).orEmpty()
        return listed.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.flatMap { line ->
            val words = line.split(Regex("\\s+"))
            if (words.first() in KERNEL_LANGUAGES) emptyList() else words.drop(1)
        }
    }

    companion object {
        /** The notation the kernel bundles, at the versions la-gram draws with: rdf2docs' copies are left out. */
        private val KERNEL_LANGUAGES = setOf("core", "archimate3", "archimate4", "basic")

        /** How long the page may say nothing before it is taken as stopped: it reports after every hundred views. */
        private const val SILENCE_MS = 120_000L

        /** What Chrome says when it cannot start inside its sandbox, and stops. */
        private const val NO_SANDBOX = "No usable sandbox"

        private val PAGE_LINK = Regex("""((?:xlink:)?href)="la-gram-page:([^"]*)"""")
        private val ASSET_LINK = Regex("""((?:xlink:)?href)="la-gram-asset:([^"]*)"""")
        private val FRAGMENT = Regex(""" data-frag="([^"]*)"""")
        private val IMAGE = Regex("""<image\b[^>]*?(?:/>|>\s*</image>)""")
        /** An image's link: its `href` or `xlink:href` attribute. */
        private val IMAGE_LINK = Regex("""(\s(?:xlink:)?href)="([^"]*)"""")
        /** A character reference or one of XML's five entities, in an attribute's value. */
        private val ENTITY = Regex("""&(?:#[xX]([0-9a-fA-F]{1,6})|#([0-9]{1,7})|(quot|apos|lt|gt|amp));""")

        /**
         * A drawing as its page shows it: each link to a concept's page made relative to the page, or left out for a
         * concept with no page; with [withIds], each fragment its shape's id as well, so that `{view}#node-…` opens
         * the page at it — the drawing first shown has them, another context's does not.
         *
         * [assetHref] gives the address of an image of a `--metamodels` folder, which the drawing names as
         * `la-gram-asset:{folder number}/{path}` ([assetImage]). An image it gives no address for is left out.
         *
         * [imageHref] gives the address an image the drawing names at an http(s) address is shown from, the address
         * given as the drawing writes it: an address a browser reads as http(s) ([MetamodelFolders.spellings]), such as
         * one that starts with `//` or has a backslash or a tab in it, counts. An image it gives no address for is left
         * out: one under a folder's metamodel that the folder has no image for.
         */
        fun forPage(
            svg: String, hrefOf: (String) -> String?, withIds: Boolean, assetHref: (String) -> String? = { null },
            imageHref: (String) -> String? = { it },
        ): String {
            val linked = PAGE_LINK.replace(svg) { m -> hrefOf(unescape(m.groupValues[2]))?.let { "${m.groupValues[1]}=\"${escape(it)}\"" } ?: "" }
            val pictured = ASSET_LINK.replace(linked) { m -> assetHref(unescape(m.groupValues[2]))?.let { "${m.groupValues[1]}=\"${escape(it)}\"" } ?: "" }
            val shown = IMAGE.replace(pictured) { image ->
                val instead = IMAGE_LINK.findAll(image.value).map { it.groupValues[2] }.filter { isWebAddress(unescape(it)) }
                    .associateWith { imageHref(unescape(it)) }
                if (instead.values.any { it == null }) "" else IMAGE_LINK.replace(image.value) { link ->
                    val address = instead[link.groupValues[2]]
                    if (address == null || address == unescape(link.groupValues[2])) link.value else "${link.groupValues[1]}=\"${escape(address)}\""
                }
            }
            return if (withIds) FRAGMENT.replace(shown) { m -> " id=\"${m.groupValues[1]}\" data-frag=\"${m.groupValues[1]}\"" } else shown
        }

        /**
         * Returns the image of a `--metamodels` folder that a drawing names as `la-gram-asset:{folder number}/{path}`,
         * given the part after `la-gram-asset:`, whose path segments are percent-encoded. Returns null for anything else.
         */
        fun assetImage(numbered: String): MetamodelFolders.Image? {
            val folder = numbered.substringBefore('/').toIntOrNull() ?: return null
            val path = numbered.substringAfter('/', "").split('/').joinToString("/") { PagePaths.decode(it) }
            return if (path.isEmpty()) null else MetamodelFolders.Image(folder, path)
        }

        /**
         * The Chrome or Chromium to run the renderer in: [given], else `CHROME_PATH`, else where Chrome or Chromium is
         * usually installed; `null` when none is found.
         */
        fun findChrome(given: String?): String? {
            val candidates = listOfNotNull(given, System.getenv("CHROME_PATH")) + listOf(
                "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                "/Applications/Chromium.app/Contents/MacOS/Chromium",
            ) + System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotEmpty() }.flatMap { dir ->
                listOf(
                    "google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "chrome",
                    "chromium-headless-shell", "chrome-headless-shell",
                ).map { File(dir, it).path }
            }
            return candidates.firstOrNull { File(it).let { f -> f.isFile && f.canExecute() } }
        }

        private fun contentType(path: String) = when (path.substringAfterLast('.', "").lowercase()) {
            "html", "" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "wasm" -> "application/wasm"
            "json" -> "application/json"
            "ttl" -> "text/turtle; charset=utf-8"
            "trig" -> "application/trig; charset=utf-8"
            "nt" -> "application/n-triples; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "application/octet-stream"
        }

        private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate { pair ->
            val (k, v) = (pair.split('=', limit = 2) + "").take(2)
            URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
        }

        /** Whether a browser reads [address] as an http(s) address, however it is spelled. */
        private fun isWebAddress(address: String) =
            MetamodelFolders.spellings(address).any { it.startsWith("http://") || it.startsWith("https://") }

        /** Returns an attribute's value as written in the drawing with its character references and entities read. */
        private fun unescape(s: String) = ENTITY.replace(s) { m ->
            val (hex, decimal, name) = m.destructured
            val code = if (hex.isNotEmpty()) hex.toInt(16) else if (decimal.isNotEmpty()) decimal.toInt() else -1
            when {
                code in 1..0x10FFFF -> String(Character.toChars(code))
                code != -1 -> m.value
                else -> when (name) { "quot" -> "\""; "apos" -> "'"; "lt" -> "<"; "gt" -> ">"; else -> "&" }
            }
        }

        private fun escape(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
    }
}
