package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.AnnotationLayer
import archi.linked.rdf2docs.notation.AnnotationLayers
import archi.linked.rdf2docs.notation.ModelLabels
import archi.linked.rdf2docs.notation.Triples
import com.sun.net.httpserver.HttpServer
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.w3c.dom.Element
import org.w3c.dom.Node
import picocli.CommandLine
import java.io.File
import java.io.StringReader
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The annotation layers of a view on its page: the notes, shapes, lines and highlights that a model keeps in an
 * `arch-vis:Overlay` over its diagrams.
 *
 * The model of these tests has a view with three layers that highlight the same element (*Main*), one with a highlight
 * that gives an element another shape (*Outline*), one that holds nothing but annotations (*Notes*), and one that no
 * layer has anything in (*Plain*).
 */
class AnnotationLayersTest {

    // ── The layers of a view ──────────────────────────────────────────────────────────────────────────────────────

    /** The names of the layers of a view that has one note in each of the layers named. */
    private fun sorted(names: List<String>): List<String> {
        val model = names.withIndex().joinToString("\n") { (n, name) ->
            "ex:layer$n a vis:Overlay ; skos:prefLabel \"$name\"@en . ex:note$n a vis:LabelNode ; vis:view ex:view ; vis:inOverlay ex:layer$n ."
        }
        return layers(model, "http://ex/view").map { it.name }
    }

    private fun layers(turtle: String, view: String): List<AnnotationLayer> {
        val prefixes = """
            @prefix vis: <https://meta.linked.archi/core-vis#> . @prefix ex: <http://ex/> . @prefix dcterms: <http://purl.org/dc/terms/> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        """.trimIndent()
        val triples = Triples(LinkedHashModel(Rio.parse(StringReader("$prefixes\n$turtle"), "", RDFFormat.TURTLE)))
        return AnnotationLayers(triples, ModelLabels(triples, { null }, emptyMap())).of(view)
    }

    @Test
    fun `the layers are sorted by name as la-gram sorts them, with the numbers in names as numbers`() {
        // The order that a browser gives with Intl.Collator('en', { numeric: true }), which la-gram uses.
        val expected = listOf(
            "(draft)", "#1 risk", "9 risks", "10 risks", "2026 plan", "a b", "a_b", "a-b", "ab", "audit", "Audit", "Board",
            "Board (draft)", "Board, January", "Board: January", "Cafe", "café", "Café 2", "Cafe 10", "Eclair", "Éclair",
            "Plans", "Plans / options", "risk Review", "Risk review", "Risks", "Risks & costs", "Risks + costs", "Sprint 9",
            "Sprint 9 notes", "Sprint 9, notes", "sprint 9b", "Sprint 10", "Sprint-9", "Uber uns", "Überblick", "Zoë", "Σχέδιο",
        )
        assertEquals(expected, sorted(expected.shuffled(java.util.Random(1))))
        assertEquals(expected, sorted(expected.reversed()))
    }

    @Test
    fun `a view's layers are those of its notes, its lines and the highlights in it, two of one name in the order of their IRIs`() {
        val model = """
            ex:view a ex:View . ex:other a ex:View .
            ex:node vis:view ex:view . ex:note vis:view ex:view ; vis:inOverlay ex:B .
            ex:line vis:view ex:view ; vis:inOverlay ex:A . ex:look vis:styleFor ex:node ; vis:inOverlay ex:C .
            ex:elsewhere vis:view ex:other ; vis:inOverlay ex:D .
            ex:A skos:prefLabel "Same"@en . ex:B skos:prefLabel "Same"@en . ex:C rdfs:label "Costs" . ex:D dcterms:title "Not in the view" .
        """.trimIndent()
        assertEquals(
            listOf(AnnotationLayer("http://ex/C", "Costs"), AnnotationLayer("http://ex/A", "Same"), AnnotationLayer("http://ex/B", "Same")),
            layers(model, "http://ex/view"),
        )
        assertEquals(listOf(AnnotationLayer("http://ex/D", "Not in the view")), layers(model, "http://ex/other"))
        assertEquals(emptyList<AnnotationLayer>(), layers(model, "http://ex/none"))
    }

    @Test
    fun `a layer without a name is called by the words of its IRI`() {
        val notes = listOf("RiskReview", "risk-review_2", "overlay").joinToString("\n") { "ex:note-$it vis:view ex:view ; vis:inOverlay ex:$it ." }
        assertEquals(listOf("overlay", "Risk Review", "risk review 2"), layers(notes, "http://ex/view").map { it.name })
    }

    // ── A view's page ─────────────────────────────────────────────────────────────────────────────────────────────

    private fun page(view: String, site: File = builtIn): String = File(site, "shop/view/$view/index.html").readText()
    private fun diagram(view: String, site: File = builtIn): String = File(site, "shop/view/$view/diagram.svg").readText()

    /** The tick boxes of a view's page, by the name beside each, and whether the page opens with it ticked. */
    private fun ticks(page: String): Map<String, Boolean> =
        Regex("""<label><input type="checkbox" data-layer="\d+" value="[^"]+"( checked)?> ([^<]+)</label>""").findAll(page)
            .associate { it.groupValues[2] to it.groupValues[1].isNotEmpty() }

    /** The notes and lines in the drawings of a page that have the class `hidden`, or are in a group that has it. */
    private fun hiddenIn(svg: String): Set<String> {
        val found = mutableSetOf<String>()
        fun visit(element: Element, hidden: Boolean) {
            val now = hidden || "hidden" in element.getAttribute("class").split(' ')
            if (now && element.hasAttribute("data-frag")) found += element.getAttribute("data-frag")
            element.childNodes.let { nodes -> (0 until nodes.length).map(nodes::item) }.filterIsInstance<Element>().forEach { visit(it, now) }
        }
        visit(parsed(svg), false)
        return found
    }

    private fun drawing(page: String): String = Regex("""<svg[^>]*class="la-diagram"[^>]*>.*?</svg>""", RegexOption.DOT_MATCHES_ALL).find(page)!!.value

    private val annotationsOfMain = setOf("node-decide", "link-decide", "node-cards-box", "node-cards", "link-cards", "node-logs", "link-logs")

    @Test
    fun `a view's page has a tick box for each of its layers, and opens with the layers hidden`() {
        for (site in listOfNotNull(builtIn, laGram)) {
            val page = page("main", site)
            assertEquals(mapOf("risk Review" to false, "Sprint 9" to false, "Sprint 10" to false), ticks(page))
            assertEquals(listOf("risk Review", "Sprint 9", "Sprint 10"), ticks(page).keys.toList(), "the first is not the layer on top")
            assertTrue("""role="group" aria-label="Annotations">Annotations <label>""" in page, "several layers have no word before them")
            assertEquals(annotationsOfMain, hiddenIn(drawing(page)))

            // The file has no trace of what is hidden: no note, no mark, and the size of the diagram alone.
            val file = diagram("main", site)
            assertTrue("Checkout" in file, "the diagram is not in the file")
            assertFalse(annotationsOfMain.any { it in file } || Regex("data-overlay|data-highlight|data-box|hidden").containsMatchIn(file), "the file has parts of a hidden layer")
            assertTrue("""viewBox="80 60 680 320"""" in file, "the file has not the size of the diagram alone")
        }
    }

    @Test
    fun `with --show-annotations a view opens with all its layers shown`() {
        val page = page("main", builtInShown)
        assertEquals(mapOf("risk Review" to true, "Sprint 9" to true, "Sprint 10" to true), ticks(page))
        assertEquals(emptySet<String>(), hiddenIn(drawing(page)))
        val file = diagram("main", builtInShown)
        assertTrue(annotationsOfMain.all { "id=\"$it\"" in file }, "an annotation is not in the file")
        assertFalse("data-overlay" in file || "data-box" in file, "the file has the marks of the layers")
        assertTrue("""viewBox="-220 -80 1250 460"""" in file, "the file does not have the size of the diagram with its layers")
    }

    @Test
    fun `a view that holds nothing but annotations opens with them shown`() {
        for (site in listOfNotNull(builtIn, laGram)) {
            val page = page("notes", site)
            assertEquals(mapOf("Sprint 9" to true, "Sprint 10" to true), ticks(page))
            assertEquals(emptySet<String>(), hiddenIn(drawing(page)))
            assertTrue("id=\"node-agenda\"" in diagram("notes", site) && "id=\"node-guests\"" in diagram("notes", site), "the notes are not in the file")
        }
    }

    @Test
    fun `a view that no layer has anything in has no tick box and no marks`() {
        for (site in listOfNotNull(builtIn, laGram)) {
            val page = page("plain", site)
            assertFalse("""class="layers"""" in page, "a tick box for no layer")
            assertFalse(Regex("""data-overlay|data-highlight|data-box|class="[^"]*\bhidden""").containsMatchIn(drawing(page)), "marks in a drawing without layers")
            assertTrue("id=\"node-note\"" in page, "a note of the diagram itself is not drawn")
        }
    }

    @Test
    fun `an annotation that is hidden is not listed among the shapes the diagram does not draw`() {
        for (site in listOfNotNull(builtIn, laGram)) assertFalse("<tr id=\"node-" in page("main", site) || "<tr id=\"link-" in page("main", site))
    }

    @Test
    fun `the built-in renderer draws each layer over the diagram, the first on top, and offers none that only highlights`() {
        val svg = drawing(page("main"))
        val order = Regex("""id="((?:node|link)-[a-z-]+)"|<g[^>]*data-overlay="(\d+)">""").findAll(svg).map { it.value.substringAfter("id=").trim('"') to it.groupValues[2] }
            .map { (id, layer) -> layer.ifEmpty { id } }.toList()
        // Sprint 10 is the lowest layer, and the risk review the top one. In each, the shapes come before the lines.
        assertEquals(
            listOf("2", "node-cards-box", "node-cards", "link-cards", "1", "node-decide", "link-decide", "0", "node-logs", "link-logs"),
            order.dropWhile { it != "2" },
        )
        assertTrue(order.takeWhile { it != "2" }.none { it in annotationsOfMain }, "an annotation is drawn as a part of the diagram: $order")
        assertFalse("#d93025" in svg || "#1a73e8" in svg, "a highlight is drawn")
        assertEquals("80 60 680 320", Regex(""" data-box="([^"]+)"""").find(svg)!!.groupValues[1])
        assertEquals("-220 -80 980 460", Regex(""" data-box-1="([^"]+)"""").find(svg)!!.groupValues[1])
        // Every layer of this view only highlights.
        assertEquals(emptyMap<String, Boolean>(), ticks(page("outline")))
        laGram?.let { assertEquals(mapOf("risk Review" to false, "Sprint 9" to false), ticks(page("outline", it))) }
    }

    // ── The page in a browser ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `with any of its layers shown, a view's page saves the drawing that la-gram makes with those layers`() {
        val site = laGram
        assumeTrue(site != null, NO_CHROME)
        val views = mapOf("main" to listOf("riskReview", "sprint-9", "sprint-10"), "outline" to listOf("riskReview", "sprint-9"))
        val contexts = listOf(null, "https://meta.linked.archi/archimate3/presentation-contexts#ExecutiveContext")
        val saved = inChrome(site!!, """
            for (const view of ['main', 'outline']) {
              const page = await open('/shop/view/' + view + '/index.html');
              const select = page.document.querySelector('select.context');
              for (const context of ['', '${contexts[1]}']) {
                select.value = context;
                select.dispatchEvent(new page.Event('change'));
                for (let shown = 0; shown < 2 ** ticks(page).length; shown++) {
                  ticks(page).forEach((tick, n) => { if (tick.checked !== Boolean(shown >> n & 1)) tick.click(); });
                  await keep([view, context, shown].join(' '), await saved(page));
                }
              }
            }
        """)
        assertEquals(2 * (8 + 4), saved.size, "files saved: ${saved.keys}")

        // One run of la-gram's renderer draws each view once for every choice of its layers.
        val choices = views.flatMap { (view, layers) ->
            (0 until (1 shl layers.size)).map { shown -> Triple(view, layers, layers.indices.filter { shown shr it and 1 == 1 }) }
        }
        val drawn = contexts.map { context ->
            CompletableFuture.supplyAsync {
                LaGramRenderer(chrome!!, MODEL).draw(
                    choices.map { (view, layers, shown) -> ViewToDraw("${SHOP}view/$view", layers.map { "${SHOP}overlay/$it" }, shown) }, listOf(context),
                )
            }
        }.map { it.get(3, TimeUnit.MINUTES) }
        for ((context, drawings) in contexts.zip(drawn)) {
            for ((view, ofView) in choices.groupBy { it.first }) {
                for ((choice, drawing) in ofView.zip(drawings.getValue("${SHOP}view/$view"))) {
                    // The line of an annotation links its own place on the view's page.
                    val pageOf = { iri: String -> "/" + iri.removePrefix(BASE).replaceFirst(Regex("(?=#|$)"), "/index.html") }
                    val expected = LaGramRenderer.forPage(drawing.opened!!, pageOf, withIds = true)
                    val case = "$view for ${context ?: "the default"} with the layers ${choice.third}"
                    val file = saved.getValue("$view ${context.orEmpty()} ${choice.third.sumOf { 1 shl it }}")
                    assertEquals(contentOf(expected), contentOf(file), case)
                    // An arrowhead or a shade that only a hidden layer uses would tell of it.
                    assertEquals(emptyList<String>(), unusedIn(file), case)
                }
            }
        }
    }

    @Test
    fun `the browser remembers what a reader shows and hides, and uses it in the site's other views`() {
        val kept = inChrome(laGram ?: builtInOrSkip(), """
            let page = await open('/shop/view/main/index.html');
            await keep('at first', state(page));
            tick(page, 'Sprint 9');
            await keep('ticked', state(page));
            page = await open('/shop/view/outline/index.html');
            await keep('in another view', state(page));
            page = await open('/shop/view/main/index.html');
            await keep('opened again', state(page));
            tick(page, 'Sprint 9');
            tick(page, 'Sprint 10');
            page = await open('/shop/view/main/index.html');
            await keep('one hidden, one shown', state(page));
            page = await open('/shop/view/notes/index.html');
            await keep('only annotations', state(page));
            for (const broken of ['{', 'null', '"text"', '[]']) {
              page.localStorage.setItem('rdf2docs-annotations', broken);
              page = await open('/shop/view/main/index.html');
              tick(page, 'risk Review');
              await keep('after ' + broken, state(page));
            }
        """)
        assertEquals("ticked: none; seen: none", kept["at first"])
        assertEquals("ticked: Sprint 9; seen: node-decide link-decide", kept["ticked"])
        assertEquals("ticked: Sprint 9; seen: none", kept["in another view"], "the view has a highlight of the layer, and no annotation")
        assertEquals("ticked: Sprint 9; seen: node-decide link-decide", kept["opened again"])
        assertEquals("ticked: Sprint 10; seen: node-cards-box node-cards link-cards", kept["one hidden, one shown"])
        assertEquals("ticked: Sprint 9, Sprint 10; seen: node-guests node-agenda", kept["only annotations"], "a view without a diagram opens empty")
        for (broken in listOf("{", "null", "\"text\"", "[]")) assertEquals("ticked: risk Review; seen: node-logs link-logs", kept["after $broken"])
    }

    @Test
    fun `a link to an annotation shows its layer and goes to it, and this is not remembered`() {
        val kept = inChrome(laGram ?: builtInOrSkip(), """
            let page = await open('/shop/view/main/index.html#node-cards');
            await keep('linked', state(page) + '; centre: ' + centre(page));
            const moved = new Promise(resolve => page.addEventListener('hashchange', resolve, { once: true }));
            page.location.hash = '#node-decide';
            await moved;
            await keep('linked within the page', state(page) + '; centre: ' + centre(page));
            page = await open('/shop/view/main/index.html#node-orders');
            await keep('linked to an element', state(page));
        """)
        assertEquals("ticked: Sprint 10; seen: node-cards-box node-cards link-cards; centre: 875 110", kept["linked"])
        assertEquals(
            "ticked: Sprint 9, Sprint 10; seen: node-cards-box node-cards link-cards node-decide link-decide; centre: -125 -30", kept["linked within the page"],
        )
        assertEquals("ticked: none; seen: none", kept["linked to an element"])
    }

    @Test
    fun `another presentation keeps the layers that are shown, and the size follows them`() {
        val kept = inChrome(laGram ?: builtInOrSkip(), """
            const page = await open('/shop/view/main/index.html');
            const show = context => {
              const select = page.document.querySelector('select.context');
              select.selectedIndex = [...select.options].findIndex(option => option.value.endsWith(context));
              select.dispatchEvent(new page.Event('change'));
            };
            const height = () => parseInt(page.document.querySelector('.diagram').style.height);
            const alone = height();
            await keep('alone', centre(page));
            tick(page, 'Sprint 9');
            await keep('with a layer', centre(page) + (height() > alone ? ', higher' : ', not higher'));
            show('ExecutiveContext');
            await keep('another presentation', state(page) + '; centre: ' + centre(page) + '; drawings: ' + page.document.querySelectorAll('svg.la-diagram').length);
            tick(page, 'Sprint 9');
            show('');
            await keep('and back', state(page) + '; centre: ' + centre(page) + (height() === alone ? ', as before' : ', not as before'));
            page.document.querySelector('[data-zoom="1"]').click();
            page.document.querySelector('[data-zoom="in"]').click();
            tick(page, 'Sprint 9');
            await keep('zoomed in', centre(page));
        """)
        assertEquals("420 220", kept["alone"])
        assertEquals("270 150, higher", kept["with a layer"])
        assertEquals("ticked: Sprint 9; seen: node-decide link-decide; centre: 270 150; drawings: 2", kept["another presentation"])
        assertEquals("ticked: none; seen: none; centre: 420 220, as before", kept["and back"])
        assertEquals("420 220", kept["zoomed in"], "a layer shown moves the place the reader has zoomed in to")
    }

    /** The ids of the definitions of a drawing that nothing in it refers to. */
    private fun unusedIn(svg: String): List<String> =
        Regex("""\bid="(d\d+-la-[\w-]+)""").findAll(svg).map { it.groupValues[1] }.filter { "#$it)" !in svg }.toList()

    /**
     * What a drawing shows, as text that is the same for two drawings of the same thing: its parts in their order, each
     * with its attributes sorted, and then the definitions that it uses. A group with nothing in it draws nothing and is
     * left out. So are a definition that nothing uses, the number in the ids of a drawing, and the presentation it was
     * made for, because presentations that look the same share one drawing.
     */
    private fun contentOf(svg: String): String {
        val root = parsed(svg.replace(Regex("""\bd\d+-la-"""), "la-").replace(Regex("""http://127\.0\.0\.1:\d+/"""), "/"))
        val definitions = root.getElementsByTagName("*").let { all -> (0 until all.length).map { all.item(it) as Element } }
            .filter { (it.parentNode as? Element)?.localName == "defs" }.associateBy { it.getAttribute("id") }
        val used = sortedMapOf<String, String>()
        fun text(node: Node): String {
            if (node !is Element) return node.nodeValue.orEmpty()
            if (node.localName == "defs") return ""
            val attributes = node.attributes.let { all -> (0 until all.length).map(all::item) }
                .filterNot { it.nodeName.startsWith("xmlns") || it.nodeName == "data-context" }.associate { it.nodeName to it.nodeValue }.toSortedMap()
            for (id in attributes.values.flatMap { value -> Regex("""#([\w-]+)""").findAll(value).map { it.groupValues[1] } }) {
                if (id in definitions && id !in used) {
                    used[id] = ""
                    used[id] = text(definitions.getValue(id))
                }
            }
            val content = node.childNodes.let { nodes -> (0 until nodes.length).joinToString("") { text(nodes.item(it)) } }
            return if (node.localName == "g" && content.isEmpty()) "" else "\n${node.localName} $attributes $content"
        }
        return text(root) + used.entries.joinToString("") { (id, definition) -> "\n$id:$definition" }
    }

    companion object {
        private const val BASE = "https://example.org/la/"
        private const val SHOP = "${BASE}shop/"
        private const val NO_CHROME = "no Chrome or Chromium to run la-gram's renderer in"
        private val MODEL = File(AnnotationLayersTest::class.java.getResource("/annotation-layers/shop.ttl")!!.toURI())
        internal val chrome = LaGramRenderer.findChrome(null)

        /** The site as each renderer draws its views: as they are by default, and with `--show-annotations`. */
        private lateinit var builtIn: File
        private lateinit var builtInShown: File

        /** The site drawn by la-gram's renderer, or null where no Chrome is installed. */
        private var laGram: File? = null

        @JvmStatic
        @BeforeAll
        fun generate(@TempDir dir: File) {
            fun site(name: String, vararg options: String): File {
                val output = File(dir, name)
                assertEquals(0, CommandLine(MainCommand()).execute("generate", "-i", MODEL.path, "-o", output.path, "--base", BASE, *options))
                return File(output, "html")
            }
            builtIn = site("built-in", "--renderer", "built-in")
            builtInShown = site("built-in-shown", "--renderer", "built-in", "--show-annotations")
            laGram = chrome?.let { site("la-gram", "--renderer", "la-gram", "--chrome", it) }
        }

        private fun builtInOrSkip(): File {
            assumeTrue(chrome != null, NO_CHROME)
            return builtIn
        }

        private fun parsed(xml: String): Element =
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(xml.byteInputStream()).documentElement

        /** What the scripts of [inChrome] use a page of the site with. */
        private val DRIVER = """
            <!DOCTYPE html><meta charset="utf-8"><title>Reader</title>
            <iframe style="width: 1300px; height: 900px"></iframe>
            <script>
            const frame = document.querySelector('iframe');
            const loaded = address => new Promise(resolve => {
              frame.addEventListener('load', () => resolve(frame.contentWindow), { once: true });
              frame.src = address;
            });
            /** Loads a page of the site and returns its window. An address that differs in its fragment alone is loaded too. */
            const open = async address => { await loaded('about:blank'); return loaded(address); };
            const keep = (name, text) => fetch('/keep/' + encodeURIComponent(name), { method: 'POST', body: text });
            const ticks = page => [...page.document.querySelectorAll('.layers input')];
            const nameOf = tick => tick.parentElement.textContent.trim();
            /** Clicks the tick box of a layer, by the layer's name. */
            const tick = (page, name) => ticks(page).find(tick => nameOf(tick) === name).click();
            const drawing = page => page.document.querySelector('svg.la-diagram:not(.hidden)');
            /** The layers that are ticked, and the annotations that are drawn, the lowest first. */
            const state = page => {
              const seen = [...drawing(page).querySelectorAll('[data-overlay] [data-frag]')].filter(part => part.getClientRects().length);
              return 'ticked: ' + (ticks(page).filter(tick => tick.checked).map(nameOf).join(', ') || 'none') +
                '; seen: ' + (seen.map(part => part.getAttribute('data-frag')).join(' ') || 'none');
            };
            /** The place in the middle of the diagram, in the view's coordinates. */
            const centre = page => {
              const { x, y, width, height } = drawing(page).viewBox.baseVal;
              return Math.round(x + width / 2) + ' ' + Math.round(y + height / 2);
            };
            /** The file that the button Download SVG would save. */
            const saved = page => {
              let file;
              page.URL.createObjectURL = blob => { file = blob; return ''; };
              page.HTMLAnchorElement.prototype.click = () => {};
              page.document.querySelector('[data-download]').click();
              return file.text();
            };
            (async () => { SCRIPT })().then(() => fetch('/done', { method: 'POST', body: '' }), error => fetch('/done', { method: 'POST', body: String(error.stack || error) }));
            </script>
        """.trimIndent()

        /**
         * Serves a site to headless Chrome and runs a script there, which uses the site's pages as a reader does. The
         * script is the body of an async function and has the functions of [DRIVER]. Returns what the script has kept with
         * `keep(name, text)`, by name.
         */
        internal fun inChrome(site: File, script: String): Map<String, String> {
            val kept = ConcurrentHashMap<String, String>()
            val done = CompletableFuture<String>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/") { exchange ->
                val path = URLDecoder.decode(exchange.requestURI.rawPath.replace("+", "%2B"), Charsets.UTF_8)
                val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
                val file = File(site, path)
                val answer = when {
                    path == "/done" -> ByteArray(0).also { done.complete(body) }
                    path.startsWith("/keep/") -> ByteArray(0).also { kept[path.removePrefix("/keep/")] = body }
                    path == "/reader.html" -> DRIVER.replace("SCRIPT", script).toByteArray()
                    file.isFile -> file.readBytes()
                    else -> null
                }
                val type = mapOf("html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css", "svg" to "image/svg+xml")
                type[path.substringAfterLast('.')]?.let { exchange.responseHeaders.add("Content-Type", it) }
                exchange.sendResponseHeaders(if (answer == null) 404 else 200, if (answer == null || answer.isEmpty()) -1 else answer.size.toLong())
                answer?.takeIf { it.isNotEmpty() }?.let { exchange.responseBody.write(it) }
                exchange.close()
            }
            server.start()
            val profile = Files.createTempDirectory("rdf2docs-reader").toFile()
            // The site is made by this test, so Chrome needs no sandbox, which it does not have in every container.
            val process = ProcessBuilder(
                chrome!!, "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--no-sandbox",
                "--disable-background-networking", "--disable-dev-shm-usage", "--window-size=1400,1000", "--user-data-dir=${profile.absolutePath}",
                "http://127.0.0.1:${server.address.port}/reader.html",
            ).redirectErrorStream(true).redirectOutput(File(profile, "chrome.log")).start()
            try {
                assertEquals("", done.get(1, TimeUnit.MINUTES), "the script stopped")
            } finally {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
                server.stop(0)
                profile.deleteRecursively()
            }
            return kept
        }
    }
}
