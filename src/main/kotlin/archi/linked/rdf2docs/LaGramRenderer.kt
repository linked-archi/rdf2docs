package archi.linked.rdf2docs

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
    fun draw(views: List<String>, contexts: List<String?>): Map<String, List<LaGramRenderer.Drawing>>
}

/**
 * The site's views drawn by la-gram's renderer, `@linked.archi/la-gram-canvas`, so that a published view looks as
 * la-gram draws it. The renderer is a page, `lagram/` in the jar (built by `scripts/la-gram-renderer/build.sh`), run
 * in headless Chrome: this serves it on 127.0.0.1 with the model file, the kernel's assets and the notation of the
 * languages the kernel does not bundle, opens it, and takes back each view's drawing for each context. Nothing is
 * fetched from elsewhere, unless a model uses a language neither the kernel nor rdf2docs has.
 */
class LaGramRenderer(
    private val chrome: String,
    private val input: File,
    private val language: String = "en",
    private val timeoutMinutes: Long = 30,
) : ViewDrawer {
    private val log = LoggerFactory.getLogger(LaGramRenderer::class.java)

    /** A view drawn for one presentation context (`null`: each language's own notation), and the shapes and lines drawn. */
    data class Drawing(val context: String?, val svg: String, val drawn: Set<String>)

    override fun draw(views: List<String>, contexts: List<String?>): Map<String, List<Drawing>> {
        if (views.isEmpty()) return emptyMap()
        val drawings = ConcurrentHashMap<String, MutableList<Drawing>>()
        val done = CompletableFuture<String>()
        val heard = AtomicLong(System.currentTimeMillis())
        val lastProgress = AtomicReference("none")
        val job = buildString {
            append("{\"model\":\"model\",\"name\":").append(SiteAssets.js(input.name))
            append(",\"language\":").append(SiteAssets.js(language))
            append(",\"views\":[").append(views.joinToString(",") { SiteAssets.js(it) }).append(']')
            append(",\"contexts\":[").append(contexts.joinToString(",") { it?.let(SiteAssets::js) ?: "null" }).append(']')
            append(",\"pack\":[").append(packFiles().joinToString(",") { SiteAssets.js(it) }).append("]}")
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
        val profile = Files.createTempDirectory("rdf2docs-chrome").toFile()
        val url = "http://127.0.0.1:${server.address.port}/index.html"
        val chromeLog = File(profile, "chrome.log")
        // Chrome will not run as root inside its sandbox, as a container's user often is.
        var sandboxed = System.getProperty("user.name") != "root"
        fun launch(): Process {
            val args = mutableListOf(
                chrome, "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--disable-extensions",
                "--disable-background-networking", "--user-data-dir=${File(profile, if (sandboxed) "user" else "user-unsandboxed").absolutePath}",
                // What the page writes to its console, and why a page crashed, for the error when the renderer stops.
                "--enable-logging=stderr",
                // A container's /dev/shm is too small for Chrome's shared memory.
                "--disable-dev-shm-usage",
            )
            if (!sandboxed) args.add("--no-sandbox")
            args.add(url)
            return ProcessBuilder(args).redirectErrorStream(true).redirectOutput(chromeLog).start()
        }
        log.info("Drawing {} views with la-gram's renderer, in {}", views.size, chrome)
        var process = launch()
        try {
            val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(timeoutMinutes)
            var errors: String? = null
            while (errors == null) {
                try {
                    errors = done.get(1, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    // Where Chrome has no sandbox to run in — a container run as a user other than root, whose
                    // seccomp profile refuses it the user namespaces it needs — it runs without one. The page is
                    // rdf2docs' own, served on 127.0.0.1 with the model.
                    if (!process.isAlive && sandboxed && NO_SANDBOX in runCatching { chromeLog.readText() }.getOrDefault("")) {
                        log.info("Chrome has no sandbox here: la-gram's renderer runs it without one")
                        sandboxed = false
                        heard.set(System.currentTimeMillis())
                        process = launch()
                        continue
                    }
                    // A page that crashed leaves Chrome running: one silent for long has stopped.
                    val stopped = when {
                        !process.isAlive -> "Chrome stopped (exit ${process.exitValue()})"
                        System.currentTimeMillis() - heard.get() > SILENCE_MS -> "the page has been silent for ${SILENCE_MS / 1000} s"
                        System.currentTimeMillis() > deadline -> "it did not finish in $timeoutMinutes minutes"
                        else -> null
                    }
                    if (stopped != null) {
                        val tail = runCatching { chromeLog.readLines().takeLast(12).joinToString("\n") }.getOrDefault("")
                        error("la-gram's renderer stopped: $stopped; last heard: ${lastProgress.get()}\n$tail".trimEnd())
                    }
                }
            }
            errors.lines().filter { it.isNotBlank() }.forEach { log.warn("la-gram's renderer: {}", it) }
        } finally {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
            server.stop(0)
            profile.deleteRecursively()
        }
        return drawings
    }

    private fun serve(exchange: HttpExchange, job: String, drawings: MutableMap<String, MutableList<Drawing>>, done: CompletableFuture<String>) {
        val path = exchange.requestURI.path
        if (exchange.requestMethod == "POST") {
            val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            when (path) {
                "/drawing" -> {
                    val query = query(exchange.requestURI.rawQuery)
                    val view = query["view"] ?: return exchange.sendResponseHeaders(400, -1)
                    val split = body.indexOf("\n\n")
                    val drawn = body.substring(0, maxOf(split, 0)).lines().filter { it.isNotBlank() }.toSet()
                    val svg = if (split < 0) body else body.substring(split + 2)
                    drawings.computeIfAbsent(view) { java.util.Collections.synchronizedList(mutableListOf()) }
                        .add(Drawing(query["context"]?.takeIf { it.isNotEmpty() }, svg, drawn))
                }
                "/done" -> done.complete(body)
                else -> return exchange.sendResponseHeaders(404, -1)
            }
            return exchange.sendResponseHeaders(204, -1)
        }
        val bytes: ByteArray? = when {
            ".." in path -> null
            path == "/" || path == "/index.html" -> resource("/lagram/index.html")
            path == "/job.json" -> job.toByteArray()
            path == "/model" -> input.readBytes()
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
        private val FRAGMENT = Regex(""" data-frag="([^"]*)"""")

        /**
         * A drawing as its page shows it: each link to a concept's page made relative to the page, or left out for a
         * concept with no page; with [withIds], each fragment its shape's id as well, so that `{view}#node-…` opens
         * the page at it — the drawing first shown has them, another context's does not.
         */
        fun forPage(svg: String, hrefOf: (String) -> String?, withIds: Boolean): String {
            val linked = PAGE_LINK.replace(svg) { m -> hrefOf(unescape(m.groupValues[2]))?.let { "${m.groupValues[1]}=\"${escape(it)}\"" } ?: "" }
            return if (withIds) FRAGMENT.replace(linked) { m -> " id=\"${m.groupValues[1]}\" data-frag=\"${m.groupValues[1]}\"" } else linked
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

        private fun contentType(path: String) = when (path.substringAfterLast('.', "")) {
            "html", "" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "wasm" -> "application/wasm"
            "json" -> "application/json"
            "ttl" -> "text/turtle; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }

        private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate { pair ->
            val (k, v) = (pair.split('=', limit = 2) + "").take(2)
            URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
        }

        private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

        private fun escape(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
    }
}
