package archi.linked.rdf2docs

import archi.linked.rdf2docs.StaticPublishingTest.Companion.BASE
import archi.linked.rdf2docs.StaticPublishingTest.Companion.GRAPH
import archi.linked.rdf2docs.StaticPublishingTest.Companion.NS
import org.eclipse.rdf4j.rio.helpers.RioCompression
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The views drawn by la-gram's renderer (`--renderer la-gram`), on their pages: a drawing's links to its concepts'
 * pages, the fragments that open a page at a shape, and a view it draws nothing of; what a run leaves behind when it
 * is stopped, or when Chrome does not start; and, where Chrome or Chromium is installed, the renderer itself drawing a
 * view.
 */
class LaGramRendererTest {

    @TempDir
    lateinit var out: File

    private val main = "${BASE}model/shop/view/main"
    private val web = "${BASE}model/shop/element/web"

    private fun generate(drawer: ViewDrawer): File {
        val html = File(out, "html").apply { mkdirs() }
        val repository = StaticPublishingTest.repositoryOf(GRAPH)
        try {
            HtmlPageGenerator.generate(repository, BASE, html, NS, drawer = drawer)
        } finally {
            repository.shutDown()
        }
        return html
    }

    @Test
    fun `a drawing's links open its concepts' pages, and only the drawing shown first names its fragments as ids`() {
        val svg = """<svg class="la-diagram"><g class="node" data-frag="node-n1"><a href="la-gram-page:$web" """ +
            """xlink:href="la-gram-page:$web"><title>Web Shop</title></a></g>""" +
            """<a href="la-gram-page:https://example.org/elsewhere?a=1&amp;b=2"></a></svg>"""
        val pages = mapOf(web to "../web/index.html")
        val first = LaGramRenderer.forPage(svg, { pages[it] }, withIds = true)
        assertTrue("""href="../web/index.html" xlink:href="../web/index.html"""" in first, first)
        assertTrue("""id="node-n1" data-frag="node-n1"""" in first, first)
        assertFalse("la-gram-page:" in first, "a link to a concept with no page is left in: $first")
        assertFalse("""id="node-n1"""" in LaGramRenderer.forPage(svg, { pages[it] }, withIds = false))
    }

    @Test
    fun `a view's page shows the drawer's drawing, the views with a layout each drawn for every context`() {
        val html = generate { views, contexts ->
            // Sketch places its node without bounds: it has no layout, and is not drawn.
            assertTrue(ViewToDraw(main) in views && views.none { it.iri == "${BASE}model/shop/view/sketch" }, "views drawn: $views")
            assertEquals(null, contexts.first())
            mapOf(main to contexts.map { context ->
                LaGramRenderer.Drawing(
                    context,
                    """<svg xmlns="http://www.w3.org/2000/svg" class="la-diagram"><g class="djs-element node" data-frag="node-n1">""" +
                        """<a href="la-gram-page:$web"><title>Web Shop</title></a></g></svg>""",
                    setOf("$main#node-n1"),
                )
            })
        }
        val page = File(html, "model/shop/view/main/index.html").readText()
        assertTrue("""id="node-n1" data-frag="node-n1"""" in page, "the drawing shown first has no target for #node-n1")
        assertTrue("""href="../../../../model/shop/element/web/index.html"""" in page, "the shape does not open its element's page")
        assertTrue("djs-element" in File(html, "model/shop/view/main/diagram.svg").readText(), "diagram.svg is not the drawer's")
    }

    @Test
    fun `a view the renderer draws nothing of has no drawing, its shapes listed`() {
        val html = generate { views, contexts -> views.associate { view -> view.iri to contexts.map { LaGramRenderer.Drawing(it, "<svg/>", emptySet()) } } }
        assertFalse(File(html, "model/shop/view/main/diagram.svg").exists(), "an empty drawing is written")
        assertTrue("""<tr id="node-n1">""" in File(html, "model/shop/view/main/index.html").readText(), "the shapes are not listed")
    }

    @Test
    fun `la-gram's renderer draws the view in Chrome, each shape and line opening its page`() {
        val chrome = LaGramRenderer.findChrome(null)
        assumeTrue(chrome != null, "no Chrome or Chromium to run la-gram's renderer in")
        val input = File(out, "shop.trig").apply { writeText(GRAPH) }
        val html = generate(LaGramRenderer(chrome!!, input))
        val svg = File(html, "model/shop/view/main/diagram.svg").readText()
        assertTrue("djs-element" in svg, "not la-gram's drawing")
        assertTrue("""id="node-n1" data-frag="node-n1"""" in svg, "no target for #node-n1")
        assertTrue("""id="link-l1" data-frag="link-l1"""" in svg, "no target for #link-l1")
        assertTrue("""href="../../../../model/shop/element/web/index.html"""" in svg, "the shape does not open its element's page")
        assertTrue("""href="../../../../model/shop/relationship/r1/index.html"""" in svg, "the line does not open its relationship's page")
    }

    @Test
    fun `la-gram's renderer draws a compressed model as it draws the same model uncompressed`() {
        val chrome = LaGramRenderer.findChrome(null)
        assumeTrue(chrome != null, "no Chrome or Chromium to run la-gram's renderer in")
        fun drawings(name: String, content: ByteArray): Map<String, List<LaGramRenderer.Drawing>> {
            val input = File(out, name).apply { writeBytes(content) }
            return LaGramRenderer(chrome!!, input).draw(listOf(ViewToDraw(main)), listOf(null))
        }
        val model = GRAPH.toByteArray()
        val expected = drawings("shop.trig", model)
        assertTrue("djs-element" in expected.getValue(main).single().svg, "not la-gram's drawing")
        assertEquals(expected, drawings("shop.trig.gz", RioCompression.GZIP.compress(model)))
        assertEquals(expected, drawings("shop.trig.zst", RioCompression.ZSTD.compress(model)))
    }

    @Test
    fun `an element drawn as its icon is filled in from the first presentation on`() {
        val chrome = LaGramRenderer.findChrome(null)
        assumeTrue(chrome != null, "no Chrome or Chromium to run la-gram's renderer in")
        val input = File(out, "icon.ttl").apply {
            writeText(
                """
                @prefix arch: <https://meta.linked.archi/core#> . @prefix arch-vis: <https://meta.linked.archi/core-vis#> .
                @prefix am: <https://meta.linked.archi/archimate3/onto#> . @prefix ex: <https://example.org/la/shop/> .
                ex:model a arch:Model ; arch:modelConformsToMetamodel <https://meta.linked.archi/archimate3/metamodel#ArchiMate3.2> .
                ex:orders a am:ApplicationComponent ; arch:inModel ex:model . ex:view a arch:View ; arch:inModel ex:model .
                ex:node a arch-vis:ArchNode ; arch-vis:view ex:view ; arch-vis:archElement ex:orders ; arch-vis:style ex:style ;
                    arch-vis:bounds-x 0 ; arch-vis:bounds-y 0 ; arch-vis:bounds-w 120 ; arch-vis:bounds-h 90 .
                ex:style a arch-vis:Style ; arch-vis:renderingMode arch-vis:IconCentric .
                """.trimIndent(),
            )
        }
        val contexts = listOf(null, "https://meta.linked.archi/archimate3/presentation-contexts#ArchitectContext")
        val drawings = LaGramRenderer(chrome!!, input).draw(listOf(ViewToDraw("https://example.org/la/shop/view")), contexts)
            .getValue("https://example.org/la/shop/view")
        assertEquals(contexts, drawings.map { it.context })
        // la-gram draws the inside of an icon as a second image under it, once it has read the icon.
        for (drawing in drawings) {
            assertTrue("la-shape-icon-insides" in drawing.svg, "the icon is not filled in for ${drawing.context ?: "the first presentation"}")
            assertFalse("data-glyph" in drawing.svg, "the drawing names where the renderer's page read the icon")
        }
    }

    @Test
    fun `where Chrome has no sandbox, as in a container run as a user other than root, the renderer runs it without one`() {
        val chrome = LaGramRenderer.findChrome(null)
        assumeTrue(chrome != null && File("/bin/sh").canExecute(), "no Chrome or Chromium to run la-gram's renderer in")
        // Stops as Chrome does where it has no sandbox, unless told to run without one; then is Chrome.
        val noSandbox = File(out, "chrome-with-no-sandbox").apply {
            writeText(
                """
                |#!/bin/sh
                |case " ${'$'}* " in *" --no-sandbox "*) exec '$chrome' "${'$'}@" ;; esac
                |echo '[ERROR:zygote_host_impl_linux.cc(130)] No usable sandbox! If this is a Debian system, …' >&2
                |exit 1
                |""".trimMargin(),
            )
            setExecutable(true)
        }
        val input = File(out, "shop.trig").apply { writeText(GRAPH) }
        val html = generate(LaGramRenderer(noSandbox.path, input))
        assertTrue("djs-element" in File(html, "model/shop/view/main/diagram.svg").readText(), "not la-gram's drawing")
    }

    /**
     * Starts `rdf2docs generate` in a JVM of its own, with [chrome] as Chrome and [temporary] as the folder for
     * temporary files.
     */
    private fun startRun(chrome: File, temporary: File): Process {
        val input = File(out, "shop.trig").apply { writeText(GRAPH) }
        return ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path, "-Djava.io.tmpdir=${temporary.path}",
            "-cp", System.getProperty("java.class.path"), "archi.linked.rdf2docs.MainKt",
            "generate", "-i", input.path, "-o", File(out, "site").path, "--base", BASE, "--chrome", chrome.path,
        ).redirectErrorStream(true).redirectOutput(File(out, "run.log")).start()
    }

    /** Waits up to 30 seconds until [condition] holds, and returns whether it does. */
    private fun holdsSoon(condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition() && System.nanoTime() < end) Thread.sleep(20)
        return condition()
    }

    private fun profilesIn(temporary: File) = temporary.list().orEmpty().filter { it.startsWith("rdf2docs-chrome") }

    @Test
    fun `a run that is stopped while Chrome draws ends Chrome with its child processes and deletes its profile`() {
        assumeTrue(File("/bin/sh").canExecute(), "no shell to run a stand-in for Chrome")
        val temporary = File(out, "temporary").apply { mkdirs() }
        // Runs on with a child process, as Chrome does, until something ends the two. It writes down their process ids.
        val ids = File(out, "ids")
        val chrome = File(out, "chrome-that-runs-on").apply {
            writeText(
                """
                |#!/bin/sh
                |sleep 60 &
                |echo "${'$'}${'$'} ${'$'}!" > '$ids.part'
                |mv '$ids.part' '$ids'
                |wait
                |""".trimMargin(),
            )
            setExecutable(true)
        }
        val run = startRun(chrome, temporary)
        val processes = try {
            assertTrue(holdsSoon { ids.exists() }, "Chrome was not started: ${File(out, "run.log").readText()}")
            assertEquals(1, profilesIn(temporary).size, "the run keeps Chrome's profile elsewhere")
            // Stops the run as `kill` does: the signal goes to Java, and not to Chrome.
            run.destroy()
            assertTrue(run.waitFor(30, TimeUnit.SECONDS), "the run does not stop")
            ids.readText().trim().split(" ").map { ProcessHandle.of(it.toLong()) }
        } finally {
            run.destroyForcibly()
        }
        try {
            assertTrue(holdsSoon { processes.none { it.isPresent && it.get().isAlive } }, "Chrome runs on without rdf2docs")
            assertEquals(emptyList<String>(), profilesIn(temporary), "Chrome's profile is left behind")
        } finally {
            processes.forEach { process -> process.ifPresent { it.destroyForcibly() } }
        }
    }

    @Test
    fun `a run whose Chrome does not start leaves no profile behind`() {
        assumeTrue(File("/bin/sh").canExecute(), "no shell scripts here")
        val temporary = File(out, "temporary").apply { mkdirs() }
        val chrome = File(out, "chrome-that-does-not-start").apply {
            writeText("#!/no/such/interpreter\n")
            setExecutable(true)
        }
        val run = startRun(chrome, temporary)
        try {
            assertTrue(run.waitFor(30, TimeUnit.SECONDS), "the run does not end")
        } finally {
            run.destroyForcibly()
        }
        assertEquals(1, run.exitValue(), File(out, "run.log").readText())
        assertEquals(emptyList<String>(), profilesIn(temporary), "Chrome's profile is left behind")
    }
}
