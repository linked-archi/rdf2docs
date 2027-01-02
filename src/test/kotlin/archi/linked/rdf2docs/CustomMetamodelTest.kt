package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.MetamodelFolders
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.LoggerFactory
import picocli.CommandLine
import java.io.File

/**
 * A model on a metamodel that rdf2docs does not carry, given as a folder with `--metamodels`: the Cloud Platform
 * metamodel of the test resources, an extension of ArchiMate 4.0 that is published nowhere. The site shows the
 * metamodel's names, groups, icons and presentation contexts, and no page asks for anything from where the metamodel
 * would be published.
 */
class CustomMetamodelTest {

    @TempDir
    lateinit var out: File

    private val cp = "https://example.org/cloudplatform/onto#"
    private val manifest = "https://example.org/cloudplatform/metamodel#CloudPlatformMetamodel"
    private val viewpoint = "https://example.org/cloudplatform/viewpoints#ServiceDependencyViewpoint"

    private fun page(path: String, root: File = site): String = File(root, "$path/index.html").readText()

    /** The type badge and the group badge of an element's page: the type's IRI, its name and its group. */
    private fun badges(path: String, root: File = site): List<String> {
        val heading = Regex("<h1>(.*?)</h1>").find(page(path, root))!!.groupValues[1]
        val type = Regex("""<span class="type-badge" title="([^"]*)">(?:<span class="ti[^>]*>.*?</span>)?([^<]*)</span>""").find(heading)!!
        val group = Regex("""<span class="group-badge">([^<]*)</span>""").find(heading)!!
        return listOf(type.groupValues[1], type.groupValues[2], group.groupValues[1])
    }

    /** The drawings of a view's page, one for each presentation context drawn differently, the one shown first first. */
    private fun drawings(path: String, root: File = site): List<String> =
        Regex("""<svg[^>]*class="la-diagram[^"]*"[^>]*>.*?</svg>""", RegexOption.DOT_MATCHES_ALL).findAll(page(path, root)).map { it.value }.toList()

    /** Every link or picture in a site's pages, drawings and scripts that points where the metamodel would be published. */
    private fun askedOfTheMetamodel(root: File): List<String> {
        val asked = Regex("""(?:src|href)=\\?"https?://example\.org/cloudplatform/[^"\\]*""")
        return root.walk().filter { it.isFile && it.extension in setOf("html", "svg", "js") }
            .flatMap { file -> asked.findAll(file.readText()).map { "${file.relativeTo(root)}: ${it.value}" } }.toList()
    }

    @Test
    fun `a folder is read as la-gram reads an upload, and a model kept in it is left out`() {
        val folders = MetamodelFolders.read(listOf(FOLDER))
        val folder = folders.folders.single()
        assertEquals(
            listOf(
                "cloudplatform-metamodel.ttl",
                "cloudplatform-notation.ttl",
                "cloudplatform-onto.ttl",
                "cloudplatform-presentation-contexts.ttl",
                "cloudplatform-tax.ttl",
                "cloudplatform-viewpoints.ttl",
                "notation-board/cloudplatform-notation-board.ttl",
            ),
            folder.documents.map { it.path },
        )
        assertEquals(setOf("icons/glyphs/gateway.svg", "icons/microservice.svg"), folder.images)
        assertEquals(listOf(manifest), folder.documents.flatMap { it.metamodels })

        // A document is found by an IRI in it as well as by its own.
        assertEquals("notation-board/cloudplatform-notation-board.ttl", folders.find("https://example.org/cloudplatform/notation-board#")?.path)
        assertEquals(
            "cloudplatform-presentation-contexts.ttl",
            folders.find("https://example.org/cloudplatform/presentation-contexts#BoardContext")?.path,
        )

        // An icon is matched to the image at the same path under the metamodel's base. An icon with no image there is
        // claimed all the same, so that it is not asked of the network.
        assertEquals(
            MetamodelFolders.Image(1, "icons/glyphs/gateway.svg"),
            folders.imageFor("https://example.org/cloudplatform/icons/glyphs/gateway.svg"),
        )
        assertNull(folders.imageFor("https://example.org/cloudplatform/icons/managed-db.svg"))
        assertTrue(folders.claims("https://example.org/cloudplatform/icons/managed-db.svg"))
        assertFalse(folders.claims("https://meta.linked.archi/archimate4/icons/node.svg"))

        // The model uses the metamodel. The board's notation set is reached through its presentation context, and what
        // the documents import from the published languages is left to rdf2docs's own copy. The viewpoints are not among
        // the six documents, because no page is made from them.
        val selection = folders.select(setOf("${cp}Microservice"), listOf(manifest))
        assertEquals(listOf(manifest), selection.metamodels)
        assertEquals(6, selection.documents.size)
        assertTrue("https://meta.linked.archi/archimate4/notation#" in selection.elsewhere, "${selection.elsewhere}")
        assertTrue("https://meta.linked.archi/archimate4/onto#" in selection.elsewhere, "${selection.elsewhere}")
    }

    @Test
    fun `the site is made with the folder's metamodel, and nothing is reported missing`() {
        assertEquals(0, generated.exit)
        assertTrue(
            generated.messages(Level.INFO).any { "from --metamodels, <$manifest>" in it },
            "the pack does not name the folder's metamodel: ${generated.messages(Level.INFO)}",
        )
        assertTrue(
            generated.messages(Level.INFO).any { "payment-platform.ttl is left out: it describes a model, not a metamodel" in it },
            "the model kept in the folder is not reported as left out",
        )
        assertEquals(emptyList<String>(), generated.messages(Level.WARN))
    }

    @Test
    fun `an element's type takes its name from the folder and its group from the folder or from its parent type`() {
        assertEquals(listOf("${cp}Microservice", "Microservice", "Application Domain"), badges("OrderService"))
        assertEquals(listOf("${cp}APIGateway", "API Gateway", "Application Domain"), badges("PaymentGateway"))
        // The folder's taxonomy places the managed database in a group of its own.
        assertEquals(listOf("${cp}ManagedDatabase", "Managed Database", "Data Services"), badges("OrderDB"))
        assertEquals(listOf("${cp}Container", "Container", "Technology Domain"), badges("OrderContainer"))
    }

    @Test
    fun `the tree lists each element under its type, and none as unclassified`() {
        val tree = File(site, "_assets/data/tree.js").readText()
        assertTrue(""""unclassified":[]""" in tree, "an element is unclassified")
        assertTrue(""""${cp}ManagedDatabase":["Managed Database",""" in tree, "the managed database type has no name")
        assertTrue(
            """["https://example.org/payments/OrderDB","Order Database","OrderDB/index.html","${cp}ManagedDatabase"]""" in tree,
            "the order database is not listed with its type",
        )
    }

    @Test
    fun `a type's icon is copied from the folder into the site and linked relative to the page`() {
        val copies = File(site, "_assets/metamodels").walk().filter { it.isFile }.map { it.relativeTo(site).invariantSeparatorsPath }.toSortedSet()
        // Only the images that are shown: no RDF document, and no image the folder does not have.
        assertEquals(sortedSetOf("_assets/metamodels/1/icons/glyphs/gateway.svg", "_assets/metamodels/1/icons/microservice.svg"), copies)
        assertArrayEquals(File(FOLDER, "icons/microservice.svg").readBytes(), File(site, "_assets/metamodels/1/icons/microservice.svg").readBytes())

        assertTrue("""<img src="../_assets/metamodels/1/icons/microservice.svg" alt="">""" in page("OrderService"))
        // The tree's script puts the path to the site's root in front of a path that starts at the site's root.
        assertTrue("""src=\"_assets/metamodels/1/icons/microservice.svg\"""" in File(site, "_assets/data/tree.js").readText())
        // The managed database's picture is not in the folder: its type is shown with the glyph it takes from ArchiMate.
        assertTrue("""<img src="https://meta.linked.archi/archimate4/icons/glyphs/application-component.svg" alt="">""" in page("OrderDB"))
    }

    @Test
    fun `no page asks for anything from where the metamodel would be published, and its IRIs are shown, not linked`() {
        val pages = site.walk().filter { it.isFile && it.extension in setOf("html", "svg", "js") }.toList()
        assertEquals(emptyList<String>(), askedOfTheMetamodel(site))
        assertTrue(pages.none { "managed-db.svg" in it.readText() }, "the missing picture is named on a page")

        assertTrue("""<span title="$manifest">Cloud Platform Metamodel</span>""" in page("PaymentPlatform"))
        assertTrue("""<span class="type-badge" title="${cp}Microservice">""" in page("OrderService"))
        assertTrue("""<span title="$viewpoint">cpvp:ServiceDependencyViewpoint</span>""" in page("ServicesView"))
    }

    @Test
    fun `the results of a query name the metamodel's IRIs without a link, and link the others`() {
        assumeTrue(AnnotationLayersTest.chrome != null, "no Chrome or Chromium to open the SPARQL page in")
        val query = "SELECT DISTINCT ?iri WHERE { ?s ?p ?iri . FILTER(isIRI(?iri)) }"
        val kept = AnnotationLayersTest.inChrome(site, """
            const page = await open('/sparql.html#query=' + encodeURIComponent('$query'));
            const results = selector => [...page.document.querySelectorAll('#results ' + selector)];
            while (!results('td').length) await new Promise(resolve => setTimeout(resolve, 50));
            await keep('linked', results('a').map(link => link.getAttribute('href')).join('\n'));
            await keep('named', results('td > span').map(name => name.title).join('\n'));
        """)
        val linked = kept.getValue("linked").lines()
        val named = kept.getValue("named").lines()
        for (own in listOf("${cp}Microservice", manifest, viewpoint)) assertTrue(own in named, "$own is not named: $named")
        assertEquals(emptyList<String>(), linked.filter { it.startsWith("https://example.org/") })
        assertTrue("OrderDB/index.html" in linked, "the order database's page is not linked: $linked")
        assertTrue("https://meta.linked.archi/archimate4/onto#Serving" in linked, "a published type is not linked: $linked")
    }

    @Test
    fun `a view offers the folder's presentation contexts and draws each with its notation set`() {
        val view = page("ServicesView")
        assertTrue("""<option value="https://example.org/cloudplatform/presentation-contexts#EngineeringContext" data-variant="0">Engineering</option>""" in view)
        assertTrue("""<option value="https://example.org/cloudplatform/presentation-contexts#BoardContext" data-variant="1">Board</option>""" in view)

        val drawn = drawings("ServicesView")
        assertEquals(2, drawn.size, "one drawing for the standard notation and one for the board's")
        val (standard, board) = drawn
        fun fills(svg: String, colour: String) = Regex("""fill="$colour"""").findAll(svg).count()
        fun labels(svg: String) = Regex("<text[^>]*>(.*?)</text>", RegexOption.DOT_MATCHES_ALL).findAll(svg)
            .map { it.groupValues[1].replace(Regex("<[^>]+>"), " ").trim().replace(Regex("\\s+"), " ") }.toList()

        // Each kind of application component is drawn as ArchiMate draws one, its descriptor based on that one.
        assertEquals(4, fills(standard, "#AFFFFF"), "the standard drawing")
        assertEquals(0, fills(standard, "#E8EAED"), "the standard drawing")
        assertEquals(
            listOf("«API Gateway» Payment Gateway", "«Microservice» Order Service", "«Microservice» Payment Service", "«Managed Database» Order Database"),
            labels(standard),
        )
        // For the board, in the board's grey, which its set gives an application component; the gateway named alone.
        assertTrue("""data-context="https://example.org/cloudplatform/presentation-contexts#BoardContext"""" in board.substringBefore('>'))
        assertEquals(4, fills(board, "#E8EAED"), "the board's drawing")
        assertEquals("Payment Gateway", labels(board).first())

        // The gateway's own glyph, from the site's copy.
        listOf(standard, board).forEach { svg ->
            assertTrue("""href="../_assets/metamodels/1/icons/glyphs/gateway.svg"""" in svg, "the gateway's glyph is not the copy")
        }
    }

    @Test
    fun `without the folder the run warns that the metamodel is missing, and its types are unclassified`(@TempDir elsewhere: File) {
        val run = run(elsewhere)
        assertEquals(0, run.exit)
        assertEquals(
            listOf(
                "The model conforms to <$manifest>, which neither the notation pack nor a --metamodels folder has. Its types " +
                    "are listed under Unclassified in the tree, and the built-in renderer draws them with the default shapes. " +
                    "To use the metamodel, give the folder that holds its files with --metamodels <folder>.",
            ),
            run.messages(Level.WARN),
        )
        val tree = File(elsewhere, "html/_assets/data/tree.js").readText()
        assertTrue(""""unclassified":[["https://example.org/payments/""" in tree, "the elements are not unclassified")
        assertTrue(run.messages(Level.INFO).none { "Not shown, being under" in it }, "addresses are listed as not shown")
    }

    @Test
    fun `a folder that cannot be used stops the run with exit code 2 before anything is written`() {
        fun assertRefused(expected: String, vararg folders: File) {
            val output = File(out, "site").apply { deleteRecursively() }
            val run = run(output, *folders.flatMap { listOf("--metamodels", it.path) }.toTypedArray())
            assertEquals(2, run.exit, expected)
            assertTrue(run.messages(Level.ERROR).any { expected in it }, "no error with '$expected': ${run.messages(Level.ERROR)}")
            assertFalse(output.exists(), "something was written")
        }
        assertRefused("there is no such folder", File(out, "missing"))
        assertRefused("this is a file, not a folder", MODEL)

        val broken = File(out, "broken").apply { mkdirs() }
        File(broken, "metamodel.ttl").writeText("@prefix arch: <https://meta.linked.archi/core#> .\nthis is not Turtle")
        assertRefused("metamodel.ttl cannot be read as Turtle", broken)

        // Two copies of one metamodel: which one is read would depend on the order of the options.
        val first = File(out, "first").also { FOLDER.copyRecursively(it) }
        val second = File(out, "second").also { FOLDER.copyRecursively(it) }
        assertRefused("Give only one of the two folders that hold them.", first, second)
    }

    @Test
    fun `a drawing's link to an image of a folder opens the site's copy, and one with no copy is left out`() {
        val svg = """<svg><image href="la-gram-asset:1/icons/glyphs/gateway.svg" xlink:href="la-gram-asset:1/icons/glyphs/gateway.svg"/>""" +
            """<image href="la-gram-asset:2/icons/my%20icon.svg"/></svg>"""
        val page = LaGramRenderer.forPage(svg, { null }, withIds = false, assetHref = { numbered ->
            LaGramRenderer.assetImage(numbered)?.takeIf { it.folder == 1 }?.let { "../_assets/metamodels/${it.folder}/${it.path}" }
        })
        assertEquals(
            """<svg><image href="../_assets/metamodels/1/icons/glyphs/gateway.svg" xlink:href="../_assets/metamodels/1/icons/glyphs/gateway.svg"/>""" +
                """<image /></svg>""",
            page,
        )
        assertEquals(MetamodelFolders.Image(2, "icons/my icon.svg"), LaGramRenderer.assetImage("2/icons/my%20icon.svg"))
        assertNull(LaGramRenderer.assetImage("icons/gateway.svg"))
        assertNull(LaGramRenderer.assetImage("1/"))
    }

    @Test
    fun `a drawing's image at an address a folder stands for is shown from the site's copy, or left out`() {
        val icons = SiteIcons(MetamodelFolders.read(listOf(FOLDER)), File(out, "site"))
        val missing = "https://example.org/cloudplatform/icons/glyphs/missing.svg"
        val svg = """<svg><image x="1" href="$missing" xlink:href="$missing"/>""" +
            """<image href="https://example.org/cloudplatform/icons/microservice.svg"></image>""" +
            """<image href="https://meta.linked.archi/archimate4/icons/glyphs/node.svg"/></svg>"""
        val page = LaGramRenderer.forPage(svg, { null }, withIds = false, imageHref = { icons.inDrawing(it, "../") })
        assertEquals(
            """<svg><image href="../_assets/metamodels/1/icons/microservice.svg"></image>""" +
                """<image href="https://meta.linked.archi/archimate4/icons/glyphs/node.svg"/></svg>""",
            page,
        )
        assertTrue(File(out, "site/_assets/metamodels/1/icons/microservice.svg").isFile)
    }

    @Test
    fun `a drawing's image at an address a folder stands for is left out however the address is spelled, and other links are kept`() {
        val icons = SiteIcons(MetamodelFolders.read(listOf(FOLDER)), File(out, "site"))
        val spelled = listOf(
            "HTTPS://Example.ORG/cloudplatform/icons/glyphs/missing.svg", "//example.org/cloudplatform/icons/glyphs/missing.svg",
            "https:\\\\example.org\\cloudplatform\\icons\\glyphs\\missing.svg", "&#x68;ttps://example.org/cloudplatform/icons/glyphs/missing.svg",
            "https://example.org//cloudplatform/icons/glyphs/missing.svg", "https://example.org/cloudplatform/icons/glyphs/missing.svg&#9;",
        )
        val kept = """<image href="../_assets/metamodels/1/icons/microservice.svg"/><image href="data:image/svg+xml,%3Csvg/%3E"/>""" +
            """<image xlink:href="#own"/>"""
        val svg = "<svg>" + spelled.joinToString("") { """<image href="$it"/>""" } + kept + "</svg>"
        assertEquals("<svg>$kept</svg>", LaGramRenderer.forPage(svg, { null }, withIds = false, imageHref = { icons.inDrawing(it, "../") }))
        // Each address is listed as the drawing gives it, its character references read and its ends trimmed.
        assertEquals(spelled.map { it.replace("&#x68;", "h").replace("&#9;", "") }.toSortedSet().toList(), icons.refused())
    }

    @Test
    fun `a run into a site made before copies the folder's images again and leaves none of an earlier run's`(@TempDir dir: File) {
        val folder = File(dir, "cloudplatform").also { FOLDER.copyRecursively(it) }
        val output = File(dir, "out")
        assertEquals(0, run(output, "--metamodels", folder.path).exit)
        val copies = File(output, "html/_assets/metamodels")
        val stale = File(copies, "2/icons/old.svg").apply { parentFile.mkdirs(); writeText(SVG) }
        File(folder, "icons/microservice.svg").writeText("""<svg xmlns="http://www.w3.org/2000/svg"><circle r="8"/></svg>""")

        assertEquals(0, run(output, "--metamodels", folder.path).exit)
        assertArrayEquals(File(folder, "icons/microservice.svg").readBytes(), File(copies, "1/icons/microservice.svg").readBytes())
        assertFalse(File(copies, "2").exists(), "an earlier run's copy is left in the site")

        // The copies are removed without following a symbolic link in their place.
        val kept = File(dir, "kept").apply { mkdirs() }
        File(kept, "keep.svg").writeText(SVG)
        copies.deleteRecursively()
        try {
            java.nio.file.Files.createSymbolicLink(copies.toPath(), kept.toPath())
        } catch (e: Exception) {
            assumeTrue(false, "symbolic links cannot be made here: ${e.message}")
        }
        assertEquals(0, run(output, "--metamodels", folder.path).exit)
        assertTrue(File(kept, "keep.svg").isFile, "a file the link pointed to was removed")
        assertFalse(java.nio.file.Files.isSymbolicLink(copies.toPath()))
        assertTrue(File(copies, "1/icons/microservice.svg").isFile)
    }

    @Test
    fun `the built-in renderer shows a folder's images from the site's copies and asks for none the folder lacks`(@TempDir dir: File) =
        assertAlteredRun(dir, laGram = false, oneFile = false)

    @Test
    fun `la-gram's renderer shows a folder's images from the site's copies and asks for none the folder lacks`(@TempDir dir: File) =
        assertAlteredRun(dir, laGram = true, oneFile = false)

    @Test
    fun `the built-in renderer asks for no image the folder lacks when the metamodel is kept in one file`(@TempDir dir: File) =
        assertAlteredRun(dir, laGram = false, oneFile = true)

    @Test
    fun `la-gram's renderer asks for no image the folder lacks when the metamodel is kept in one file`(@TempDir dir: File) =
        assertAlteredRun(dir, laGram = true, oneFile = true)

    /**
     * Generates the site of [altered] into [dir] with la-gram's renderer when [laGram] is set, otherwise with the
     * built-in one, and checks it with [assertAltered]. The test is skipped when la-gram's renderer is asked for and
     * there is no Chrome or Chromium to run it in.
     */
    private fun assertAlteredRun(dir: File, laGram: Boolean, oneFile: Boolean) {
        val chrome = if (laGram) LaGramRenderer.findChrome(null) else null
        assumeTrue(!laGram || chrome != null, "no Chrome or Chromium to run la-gram's renderer in")
        val (folder, model) = altered(dir, oneFile)
        if (oneFile) assertEquals(1, MetamodelFolders.read(listOf(folder)).folders.single().documents.size, "the metamodel is not in one file")
        val renderer = if (laGram) arrayOf("--renderer", "la-gram", "--chrome", chrome!!) else emptyArray()
        val run = run(File(dir, "out"), *renderer, "--metamodels", folder.path, model = model)
        assertEquals(0, run.exit)
        assertEquals(emptyList<String>(), run.messages(Level.WARN))
        // The icons of the lists and the tree that are not shown, and the images the built-in renderer does not draw.
        // la-gram's renderer reports the images it does not draw itself (below). The built-in renderer cannot read an
        // address written with backslashes, so it never asks for the third missing picture and does not list it.
        val listed = listOf("https://example.org/cloudplatform/icons/glyphs/gateway.svg", "https://example.org/cloudplatform/icons/managed-db.svg")
        val drawn = listOf(
            "HTTPS://Example.ORG/elsewhere/../cloudplatform/pictures/missing.svg", "https://example.org/cloudplatform/icons/none.svg",
            "https://user@EXAMPLE.org.:0443/elsewhere/%2E%2e/cloud%70latform/pictures/missing2.svg",
            "https://example.org//cloudplatform/pictures/missing4.svg",
        )
        assertEquals(
            "Not shown, being under a --metamodels folder's metamodel and in no folder: " +
                (if (laGram) listed else (listed + drawn).sorted()).joinToString(", "),
            run.messages(Level.INFO).singleOrNull { "Not shown, being under" in it },
        )
        val site = File(dir, "out/html")
        if (laGram) {
            assertEquals(
                "la-gram's renderer: not asked of the network, being under a --metamodels folder's metamodel: " +
                    "HTTPS://Example.ORG/elsewhere/../cloudplatform/pictures/missing.svg, " +
                    "https://example.org//cloudplatform/pictures/missing4.svg, " +
                    "https://example.org/cloudplatform/icons/glyphs/gateway.svg, https://example.org/cloudplatform/icons/none.svg, " +
                    "https://user@EXAMPLE.org.:0443/elsewhere/%2E%2e/cloud%70latform/pictures/missing2.svg, " +
                    "https:\\\\example.org\\cloudplatform\\pictures\\missing3.svg",
                run.messages(Level.INFO).singleOrNull { "not asked of the network" in it },
            )
            assertTrue("djs-element" in File(site, "ServicesView/diagram.svg").readText(), "not la-gram's drawing")
        }
        assertAltered(site)
    }

    /**
     * Checks that the site in [root] shows what [altered] changes. No drawing may show an image that the folder lacks,
     * or paint with another document. The folder's icons must be drawn from the site's copies in every drawing. That
     * includes the board context, whose notation for an application component has no icon of its own and takes
     * ArchiMate's through `arch-vis:basedOn`. The archive's picture must be in every drawing too, although la-gram's
     * canvas draws a picture only once it has loaded it to measure it.
     */
    private fun assertAltered(root: File) {
        assertEquals(emptyList<String>(), askedOfTheMetamodel(root))
        // The taxonomy, read from a file whose name has two dots in it.
        assertEquals(listOf("${cp}ManagedDatabase", "Managed Database", "Data Services"), badges("OrderDB", root))
        val all = drawings("ServicesView", root) + File(root, "ServicesView/diagram.svg").readText()
        val outsidePaint = Regex("""url\((?![ \t\n\r\f]*(?:['"][ \t\n\r\f]*)?#)""", RegexOption.IGNORE_CASE)
        for (svg in all) {
            assertFalse("gateway.svg" in svg, "the gateway's glyph, which the folder does not have, is drawn")
            assertFalse("none.svg" in svg, "the reports' own icon, which the folder does not have, is drawn")
            assertNull(Regex("""missing\d?\.svg""").find(svg)?.value, "a picture the folder does not have is drawn")
            assertFalse("paint.svg" in svg, "a shape is painted with another document")
            assertFalse("archimate4/icons/glyphs/application-component.svg" in svg, "the ledger's glyph is ArchiMate's own")
            assertTrue("""href="../_assets/metamodels/1/pictures/photo.SVG"""" in svg, "the archive's picture is not the copy")
            assertEquals(null, outsidePaint.find(svg)?.let { svg.substring(it.range.first, minOf(svg.length, it.range.first + 80)) },
                "a shape is painted with another document")
            assertTrue("""href="../_assets/metamodels/1/icons/own.svg"""" in svg, "the audit log's own icon is not the copy")
            // ArchiMate's glyph of an application component, for the ledger, from the one image of the folders by its name.
            assertTrue("""href="../_assets/metamodels/1/icons/application-component.svg"""" in svg, "the ledger's glyph is not the copy")
        }
    }

    @Test
    fun `an image whose name has a space is copied under its own name and linked with the space percent-encoded`() {
        val folder = File(out, "spaced/icons").apply { mkdirs() }.parentFile
        File(folder, "icons/my icon.svg").writeText("""<svg xmlns="http://www.w3.org/2000/svg"/>""")
        val site = File(out, "site")
        val icons = SiteIcons(MetamodelFolders.read(listOf(folder)), site)
        assertEquals("_assets/metamodels/1/icons/my%20icon.svg", icons.copy(MetamodelFolders.Image(1, "icons/my icon.svg")))
        assertTrue(File(site, "_assets/metamodels/1/icons/my icon.svg").isFile)
        assertNull(icons.copy(MetamodelFolders.Image(1, "icons/none.svg")))
    }

    @Test
    fun `la-gram's renderer draws the view with the folder's notation and the site's copies of its images`(@TempDir elsewhere: File) {
        val chrome = LaGramRenderer.findChrome(null)
        assumeTrue(chrome != null, "no Chrome or Chromium to run la-gram's renderer in")
        val run = run(elsewhere, "--renderer", "la-gram", "--chrome", chrome!!, "--metamodels", FOLDER.path)
        assertEquals(0, run.exit)
        assertTrue(run.messages(Level.INFO).any { "metamodels loaded: 2 of 2" in it }, "the renderer did not load both metamodels")
        assertTrue(run.messages(Level.INFO).none { "not asked of the network" in it }, "the renderer refused an image")

        val svg = File(elsewhere, "html/ServicesView/diagram.svg").readText()
        assertTrue("djs-element" in svg, "not la-gram's drawing")
        assertTrue("«Microservice»" in svg, "the folder's label is not drawn")
        // The folder's types are based on ArchiMate's application component, and the board gives them other colours.
        val drawings = drawings("ServicesView", File(elsewhere, "html"))
        assertEquals(2, drawings.size)
        for ((drawing, fill) in drawings zip listOf("#AFFFFF", "#E8EAED")) {
            assertTrue("fill=\"$fill\"" in drawing, "the colour $fill is not drawn")
            assertTrue("archimate4/icons/glyphs/application-component.svg" in drawing, "ArchiMate's glyph is not drawn")
        }
        assertTrue("""href="../_assets/metamodels/1/icons/glyphs/gateway.svg"""" in svg, "the gateway's glyph is not the copy")
        assertFalse("la-gram-asset:" in svg || "data-glyph" in svg, "an address that only the renderer's page has is left in")
        // A shape names its type's IRI as data (data-type-iri), which asks nothing of the network.
        assertFalse(Regex("""(?:src|href)="https?://example\.org/cloudplatform/""").containsMatchIn(svg), "the drawing asks for an image where the metamodel would be published")
    }

    /** What a run of `rdf2docs generate` returned, and the messages it logged. */
    class Run(val exit: Int, private val events: List<Pair<Level, String>>) {
        fun messages(level: Level): List<String> = events.filter { it.first == level }.map { it.second }
    }

    companion object {
        private val FOLDER = File(CustomMetamodelTest::class.java.getResource("/custom-metamodel/cloudplatform")!!.toURI())

        /** The model, kept in its metamodel's folder. */
        private val MODEL = File(FOLDER, "payment-platform.ttl")

        private const val SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16"/>"""

        /**
         * Copies the folder and the model into [dir] for the cases the folder does not have, and returns the copies:
         * - the folder lacks the gateway's glyph, and its taxonomy's file has two dots in its name;
         * - it has an image named as ArchiMate's glyph of an application component, and the model an application
         *   component, the ledger, in the view;
         * - the model has two more application components in the view, each drawn with an icon of its own: the audit
         *   log with one from the folder, and the reports with one under the metamodel's base that the folder does
         *   not have. They are application components because la-gram's canvas draws a node's own icon only when
         *   the node's type is drawn with an icon, and the folder's types are not. The reports are also painted with
         *   other documents under the metamodel's base, `url(…)`, which core-vis does not allow as a colour;
         * - the model has one more application component in the view, the archive, with a picture of its own from the
         *   folder at the default position, the top left corner, in a file whose extension is in capitals, and painted
         *   with a colour whose `url(` is written with a CSS escape;
         * - the model has three more application components in the view, the mirror, the echo and the relay, each
         *   filled with a picture of its own that the folder does not have. Their addresses are under the metamodel's
         *   base, but spelled as a browser also reads them: with capitals and a `..` segment; with a user name, the
         *   default port, a trailing dot and percent-encoding; and with backslashes.
         *
         * With [oneFile], the folder's RDF documents are joined into one Turtle file, whose manifest is then the only
         * thing that claims the metamodel's base.
         */
        private fun altered(dir: File, oneFile: Boolean = false): Pair<File, File> {
            val folder = File(dir, "cloudplatform").also { FOLDER.copyRecursively(it) }
            File(folder, "icons/glyphs/gateway.svg").delete()
            File(folder, "cloudplatform-tax.ttl").renameTo(File(folder, "cloudplatform..tax.ttl"))
            File(folder, "icons/own.svg").writeText(SVG)
            File(folder, "icons/application-component.svg").writeText(SVG)
            File(folder, "pictures").mkdirs()
            File(folder, "pictures/photo.SVG").writeText(SVG)
            val model = File(dir, "payment-platform.ttl")
            File(folder, "payment-platform.ttl").renameTo(model)
            if (oneFile) {
                val documents = folder.walk().filter { it.isFile && it.extension == "ttl" }.sortedBy { it.invariantSeparatorsPath }.toList()
                val joined = documents.joinToString("\n") { it.readText() }
                documents.forEach { it.delete() }
                File(folder, "notation-board").delete()
                File(folder, "cloudplatform.ttl").writeText(joined)
            }
            model.appendText(
                """

                :Ledger a am4:ApplicationComponent ; skos:prefLabel "Ledger"@en ; arch:inModel :PaymentPlatform .
                v:Ledger a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Ledger ;
                    arch-vis:bounds-x "600.0"^^xsd:double ; arch-vis:bounds-y "160.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double .
                :Audit a am4:ApplicationComponent ; skos:prefLabel "Audit Log"@en ; arch:inModel :PaymentPlatform .
                v:Audit a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Audit ;
                    arch-vis:bounds-x "600.0"^^xsd:double ; arch-vis:bounds-y "280.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ;
                        arch-vis:iconSymbol "https://example.org/cloudplatform/icons/own.svg"^^xsd:anyURI ] .
                :Reports a am4:ApplicationComponent ; skos:prefLabel "Reports"@en ; arch:inModel :PaymentPlatform .
                v:Reports a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Reports ;
                    arch-vis:bounds-x "40.0"^^xsd:double ; arch-vis:bounds-y "220.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ;
                        arch-vis:iconSymbol "https://example.org/cloudplatform/icons/none.svg"^^xsd:anyURI ;
                        arch-vis:fillColor "url(https://example.org/cloudplatform/paint.svg#fill)" ;
                        arch-vis:lineColor "url('https://example.org/cloudplatform/paint.svg#line')" ;
                        arch-vis:fontColor "URL( //example.org/cloudplatform/paint.svg#font )" ] .
                :Archive a am4:ApplicationComponent ; skos:prefLabel "Archive"@en ; arch:inModel :PaymentPlatform .
                v:Archive a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Archive ;
                    arch-vis:bounds-x "40.0"^^xsd:double ; arch-vis:bounds-y "340.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ;
                        arch-vis:image "https://example.org/cloudplatform/pictures/photo.SVG"^^xsd:anyURI ;
                        arch-vis:fillColor "\\75 rl(https://example.org/cloudplatform/paint.svg#escaped)" ] .
                :Mirror a am4:ApplicationComponent ; skos:prefLabel "Mirror"@en ; arch:inModel :PaymentPlatform .
                v:Mirror a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Mirror ;
                    arch-vis:bounds-x "600.0"^^xsd:double ; arch-vis:bounds-y "400.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ; arch-vis:imagePosition arch-vis:Fill ;
                        arch-vis:image "HTTPS://Example.ORG/elsewhere/../cloudplatform/pictures/missing.svg"^^xsd:anyURI ] .
                :Echo a am4:ApplicationComponent ; skos:prefLabel "Echo"@en ; arch:inModel :PaymentPlatform .
                v:Echo a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Echo ;
                    arch-vis:bounds-x "820.0"^^xsd:double ; arch-vis:bounds-y "160.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ; arch-vis:imagePosition arch-vis:Fill ;
                        arch-vis:image "https://user@EXAMPLE.org.:0443/elsewhere/%2E%2e/cloud%70latform/pictures/missing2.svg"^^xsd:anyURI ] .
                :Relay a am4:ApplicationComponent ; skos:prefLabel "Relay"@en ; arch:inModel :PaymentPlatform .
                v:Relay a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Relay ;
                    arch-vis:bounds-x "820.0"^^xsd:double ; arch-vis:bounds-y "280.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ; arch-vis:imagePosition arch-vis:Fill ;
                        arch-vis:image "https:\\\\example.org\\cloudplatform\\pictures\\missing3.svg"^^xsd:anyURI ] .
                :Fold a am4:ApplicationComponent ; skos:prefLabel "Fold"@en ; arch:inModel :PaymentPlatform .
                v:Fold a arch-vis:ArchNode ; arch-vis:view :ServicesView ; arch-vis:archElement :Fold ;
                    arch-vis:bounds-x "820.0"^^xsd:double ; arch-vis:bounds-y "400.0"^^xsd:double ;
                    arch-vis:bounds-w "170.0"^^xsd:double ; arch-vis:bounds-h "70.0"^^xsd:double ;
                    arch-vis:style [ a arch-vis:Style ; arch-vis:imagePosition arch-vis:Fill ;
                        arch-vis:image "https://example.org//cloudplatform/pictures/missing4.svg"^^xsd:anyURI ] .
                """.trimIndent(),
            )
            return folder to model
        }

        /** The site made with the folder, shared by the tests that only read it. */
        private lateinit var site: File
        private lateinit var generated: Run

        @JvmStatic
        @BeforeAll
        fun generate(@TempDir output: File) {
            generated = run(output, "--metamodels", FOLDER.path)
            site = File(output, "html")
        }

        /**
         * Runs `rdf2docs generate` on [model] into [output], with the built-in renderer unless [options] name another,
         * and returns its exit code and the messages it logged.
         */
        private fun run(output: File, vararg options: String, model: File = MODEL): Run {
            val appender = ListAppender<ILoggingEvent>().apply { start() }
            val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
            root.addAppender(appender)
            try {
                val renderer = if ("--renderer" in options) emptyArray() else arrayOf("--renderer", "built-in")
                val exit = CommandLine(MainCommand()).execute(
                    "generate", "-i", model.path, "-o", output.path, "--base", "https://example.org/payments", *renderer, *options,
                )
                return Run(exit, appender.list.map { it.level to it.formattedMessage })
            } finally {
                root.detachAppender(appender)
            }
        }
    }
}
