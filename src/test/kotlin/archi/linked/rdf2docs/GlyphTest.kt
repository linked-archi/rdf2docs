package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.GlyphBox
import archi.linked.rdf2docs.notation.Glyphs
import archi.linked.rdf2docs.notation.GradientVector
import archi.linked.rdf2docs.notation.MetamodelFolders
import archi.linked.rdf2docs.notation.ReadGlyph
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.w3c.dom.Element
import java.io.File
import java.util.Base64
import kotlin.math.abs
import kotlin.math.max

/**
 * How the built-in renderer reads a glyph and draws an element as its icon (`arch-vis:IconCentric`), which is how
 * la-gram 0.7.0 does both.
 */
class GlyphTest {

    @TempDir
    lateinit var out: File

    private val meta = "https://meta.linked.archi/"

    /** The text of a file that the jar carries for la-gram's renderer, by its path under meta.linked.archi. */
    private fun carried(path: String): String =
        requireNotNull(GlyphTest::class.java.getResourceAsStream("/lagram/assets/$path")) { "the jar does not carry $path" }.use { it.readBytes().toString(Charsets.UTF_8) }

    private fun glyph(path: String): ReadGlyph = requireNotNull(Glyphs.read(carried(path))) { "$path is not read as a glyph" }

    private fun svg(parts: String, viewBox: String = "0 0 160 160") = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"$viewBox\">$parts</svg>"

    /** What a glyph made of [parts] paints of its view box, or null where that is not measured. */
    private fun painted(parts: String, viewBox: String = "0 0 160 160"): GlyphBox? =
        requireNotNull(Glyphs.read(svg(parts, viewBox))) { "not read as a glyph" }.figure.painted

    /** The root of the SVG document that a `data:` URI holds. */
    private fun document(uri: String): Element {
        val prefix = "data:image/svg+xml;base64,"
        assertTrue(uri.startsWith(prefix), uri.take(40))
        val text = String(Base64.getDecoder().decode(uri.removePrefix(prefix)), Charsets.UTF_8)
        return requireNotNull(Glyphs.parse(text)) { "not an SVG document: $text" }.documentElement
    }

    private fun children(holder: Element): List<Element> = (0 until holder.childNodes.length).mapNotNull { holder.childNodes.item(it) as? Element }

    /** Every element under [holder], in the order of the document. */
    private fun parts(holder: Element): List<Element> = children(holder).flatMap { listOf(it) + parts(it) }

    // ── What a glyph paints ─────────────────────────────────────────────────

    @Test
    fun `what each glyph of the notations paints is measured as Chrome measures it, to within a pixel`() {
        val rows = requireNotNull(GlyphTest::class.java.getResourceAsStream("/notation/glyphs-painted-in-chrome.tsv")) { "no measurements" }
            .use { it.readBytes().toString(Charsets.UTF_8) }.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("\t") }
        assertEquals(104, rows.size)
        val otherThanChrome = mutableListOf<String>()
        for ((path, viewBox, inChrome) in rows) {
            val figure = glyph(path).figure
            assertEquals(viewBox, figure.viewBox.text, path)
            val measured = requireNotNull(figure.painted) { "$path is not measured" }
            val (x, y, width, height) = inChrome.split(" ").map(String::toDouble)
            // The left, top, right and bottom edge, each against Chrome's.
            val apart = listOf(measured.x - x, measured.y - y, measured.x + measured.width - (x + width), measured.y + measured.height - (y + height)).map(::abs)
            // One pixel of the 320 that the glyph is drawn across to be measured, in the glyph's units.
            val pixel = max(figure.viewBox.width, figure.viewBox.height) / 320
            assertTrue(apart.all { it <= pixel + 0.011 }, "$path paints ${measured.text}, in Chrome $inChrome")
            if (apart.any { it > 0.001 }) otherThanChrome += "$path ${measured.text} / $inChrome"
        }
        // Java and Chrome smooth an edge differently, so the last row of pixels at the tip of a sharp corner counts as
        // painted in one and not in the other. That is so for few glyphs.
        assertTrue(otherThanChrome.size <= rows.size / 20, "measured otherwise than in Chrome: $otherThanChrome")
    }

    @Test
    fun `a glyph's lines count with their width, their caps and their joins`() {
        assertEquals(GlyphBox(40.0, 40.0, 80.0, 80.0), painted("""<rect x="40" y="40" width="80" height="80"/>"""))
        assertEquals(GlyphBox(35.0, 35.0, 90.0, 90.0), painted("""<rect x="40" y="40" width="80" height="80" fill="none" stroke="#333333" stroke-width="10"/>"""))
        assertEquals(GlyphBox(35.0, 35.0, 90.0, 90.0), painted("""<rect x="40" y="40" width="80" height="80" style="fill:none; stroke:#333333; stroke-width:10"/>"""))
        val line = """<line x1="20" y1="80" x2="140" y2="80" stroke="#333333" stroke-width="10""""
        assertEquals(GlyphBox(20.0, 75.0, 120.0, 10.0), painted("$line/>"))
        assertEquals(GlyphBox(15.0, 75.0, 130.0, 10.0), painted("$line stroke-linecap=\"round\"/>"))
        assertEquals(GlyphBox(15.0, 75.0, 130.0, 10.0), painted("$line stroke-linecap=\"square\"/>"))
        // A corner is drawn to a point, unless the point would be more than four times the line's half width away.
        val corner = """<polyline points="40,120 80,40 120,120" fill="none" stroke="#333333" stroke-width="10""""
        val pointed = requireNotNull(painted("$corner/>"))
        val rounded = requireNotNull(painted("$corner stroke-linejoin=\"round\"/>"))
        assertEquals(35.0, rounded.y)
        assertTrue(pointed.y < 30 && pointed.y > 28, "a pointed corner reaches to ${pointed.y}")
        // A circle drawn as two arcs, as the glyphs draw one.
        assertEquals(GlyphBox(30.0, 30.0, 100.0, 100.0), painted("""<path d="M80 30a50 50 0 1 1 0 100a50 50 0 1 1 0-100Z"/>"""))
        assertEquals(GlyphBox(25.0, 25.0, 110.0, 110.0), painted("""<circle cx="80" cy="80" r="50" fill="none" stroke="black" stroke-width="10"/>"""))
    }

    @Test
    fun `a transform, a mask and the view box count as they are drawn`() {
        val line = """<line x1="20" y1="80" x2="140" y2="80" stroke="#333333" stroke-width="10""""
        assertEquals(GlyphBox(75.0, 20.0, 10.0, 120.0), painted("$line transform=\"rotate(90 80 80)\"/>"))
        assertEquals(GlyphBox(30.0, 85.0, 120.0, 10.0), painted("<g transform=\"translate(10 10)\">$line/></g>"))
        // What the view box cuts off is not painted.
        assertEquals(GlyphBox(0.0, 40.0, 60.0, 80.0), painted("""<rect x="-20" y="40" width="80" height="80"/>"""))
        assertEquals(GlyphBox(8.0, 8.0, 8.0, 8.0), painted("""<rect x="8" y="8" width="20" height="20"/>""", viewBox = "0 0 16 16"))
        // A mask hides what lies where it is black.
        val masked = """<mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="160" height="160"><rect width="160" height="160" fill="white"/>""" +
            """<rect x="80" width="80" height="160" fill="black"/></mask><rect x="40" y="40" width="80" height="80" mask="url(#m)"/>"""
        assertEquals(GlyphBox(40.0, 40.0, 40.0, 80.0), painted(masked))
        // A part that is nearly transparent is not painted, and neither is one without a fill and a line.
        assertNull(painted("""<rect x="40" y="40" width="80" height="80" opacity="0.1"/>"""))
        assertEquals(GlyphBox(40.0, 40.0, 80.0, 80.0), painted("""<rect x="40" y="40" width="80" height="80" opacity="0.2"/>"""))
        assertNull(painted("""<rect x="40" y="40" width="80" height="80" fill="none"/>"""))
        assertNull(painted("""<g display="none"><rect x="40" y="40" width="80" height="80"/></g>"""))
        // An editor's own notes are not drawn, as in a browser.
        assertEquals(GlyphBox(40.0, 40.0, 80.0, 80.0), painted("""<rect x="40" y="40" width="80" height="80"/><n:note xmlns:n="https://example.org/notes">a note</n:note>"""))
    }

    @Test
    fun `a glyph with a part that is not measured is drawn from its whole view box`() {
        val box = """<rect x="40" y="40" width="80" height="80"/>"""
        for (part in listOf(
            """<text x="10" y="80">A</text>""", """<style>rect{fill:none}</style>""", """<use href="#a"/>""", """<image href="data:image/png;base64,AAAA" width="10" height="10"/>""",
            """<svg viewBox="0 0 10 10"><rect width="5" height="5"/></svg>""", """<rect width="10" height="10" clip-path="url(#c)"/>""", """<rect width="10" height="10" filter="url(#f)"/>""",
            """<rect width="1em" height="10"/>""", """<path d="M10 10 L"/>""",
        )) {
            val read = requireNotNull(Glyphs.read(svg(box + part))) { part }
            assertNull(read.figure.painted, part)
            assertEquals(GlyphBox(0.0, 0.0, 160.0, 160.0), read.figure.box, part)
            assertEquals("0 0 160 160", document(read.figure.uriAt(100.0, 100.0)).getAttribute("viewBox"), part)
        }
    }

    @Test
    fun `a glyph that would take long to draw is not measured, or is drawn in a shorter way`() {
        val dot = "<rect width=\"1\" height=\"1\"/>"
        assertEquals(GlyphBox(0.0, 0.0, 1.0, 1.0), painted(dot.repeat(20_000)))
        assertNull(painted(dot.repeat(20_001)))
        val masked = "<mask id=\"m\" maskUnits=\"userSpaceOnUse\" x=\"0\" y=\"0\" width=\"160\" height=\"160\"><rect width=\"160\" height=\"160\" fill=\"white\"/></mask>"
        assertNull(painted(masked + "<rect width=\"1\" height=\"1\" mask=\"url(#m)\"/>".repeat(257)))
        // Dashes far shorter than a pixel paint what a solid line paints.
        val line = "<line x1=\"20\" y1=\"80\" x2=\"140\" y2=\"80\" stroke=\"#333333\" stroke-width=\"10\""
        assertEquals(GlyphBox(20.0, 75.0, 120.0, 10.0), painted("$line stroke-dasharray=\"0.00001\"/>"))
        // Dashes of 10 units with gaps of 20: the last one of a line 120 units long ends 20 units before the line does.
        assertEquals(GlyphBox(20.0, 75.0, 100.0, 10.0), painted("$line stroke-dasharray=\"10 20\"/>"))
    }

    @Test
    fun `text that is not a glyph's is not read`() {
        assertNull(Glyphs.read("not SVG"))
        assertNull(Glyphs.read("""<svg viewBox="0 0 16 16"><rect width="8" height="8"/></svg>"""), "no SVG namespace")
        assertNull(Glyphs.read("""<html xmlns="http://www.w3.org/1999/xhtml"><body/></html>"""))
        assertNull(Glyphs.read("""<svg xmlns="http://www.w3.org/2000/svg"><rect width="8" height="8"/></svg>"""), "neither a view box nor a size")
        assertNull(Glyphs.read("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16"><rect width="8" height="8"></svg>"""), "not well-formed")
        // A document type can name a file to read, so a document with one is refused.
        assertNull(Glyphs.read("""<!DOCTYPE svg [<!ENTITY file SYSTEM "file:///etc/hosts">]><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16"><desc>&file;</desc></svg>"""))
        // Parts nested this deep are in no glyph. Reading one goes into its groups one call deeper each.
        assertNull(Glyphs.read(svg("<g>".repeat(64) + "</g>".repeat(64))))
        assertNotNull(Glyphs.read(svg("<g>".repeat(60) + "</g>".repeat(60))))
        // A glyph without a view box has its size as one.
        val sized = requireNotNull(Glyphs.read("""<svg xmlns="http://www.w3.org/2000/svg" width="16px" height="16"><rect x="4" y="4" width="8" height="8"/></svg>"""))
        assertEquals(GlyphBox(0.0, 0.0, 16.0, 16.0), sized.figure.viewBox)
        assertEquals(GlyphBox(4.0, 4.0, 8.0, 8.0), sized.figure.painted)
    }

    // ── A glyph's insides ───────────────────────────────────────────────────

    @Test
    fun `the insides of a glyph are the parts that it leaves unfilled and that enclose something`() {
        // An actor's head is an inside. Its body, arms and legs are lines.
        val actor = document(requireNotNull(glyph("archimate4/icons/glyphs/actor.svg").insides).filled("#ffcc00"))
        val head = parts(actor).single()
        assertEquals("path", head.localName)
        assertEquals("#ffcc00", head.getAttribute("fill"))
        assertEquals("none", head.getAttribute("stroke"))
        assertEquals("fill:#ffcc00;stroke:none", head.getAttribute("style"))

        // A component's body and its two tabs are insides. The mask that the glyph defines is kept as it is.
        val component = document(requireNotNull(glyph("archimate4/icons/glyphs/application-component.svg").insides).filled("#ffcc00"))
        val mask = parts(component).single { it.localName == "mask" }
        assertEquals(listOf("white", "black", "black"), children(mask).map { it.getAttribute("fill") })
        val insides = parts(component).filter { it.localName == "rect" && it.parentNode == component }
        assertEquals(4, insides.size)
        assertTrue(insides.all { it.getAttribute("fill") == "#ffcc00" && it.getAttribute("stroke") == "none" }, insides.map { it.getAttribute("fill") }.toString())

        // A glyph that is all lines has no insides, and neither has one that is solid.
        assertNull(glyph("archimate4/icons/glyphs/plateau.svg").insides)
        val lines = """<line x1="20" y1="80" x2="140" y2="80" stroke="#333333"/><polyline points="50,155 80,105 110,155" fill="none" stroke="#333333"/>"""
        assertNull(requireNotNull(Glyphs.read(svg(lines))).insides)
        assertNull(requireNotNull(Glyphs.read(svg("""<rect x="40" y="40" width="80" height="80" fill="#333333"/>"""))).insides)
    }

    @Test
    fun `an inside may be unfilled by its group or its style, and may be a box that is open at one side`() {
        fun insides(parts: String): List<Element> =
            Glyphs.read(svg(parts))?.insides?.let { found -> parts(document(found.filled("#ffcc00"))).filter { it.getAttribute("fill") == "#ffcc00" } } ?: emptyList()

        // The group leaves its parts unfilled. The rectangle encloses something, the line does not.
        val grouped = insides("""<g fill="none" stroke="#333333"><rect x="40" y="40" width="80" height="80"/><line x1="0" y1="0" x2="160" y2="160"/></g>""")
        assertEquals(listOf("rect"), grouped.map { it.localName })
        assertEquals("g", (grouped.single().parentNode as Element).localName)
        // What the style says is after it, so that the style does not paint over the fill.
        val styled = insides("""<rect x="40" y="40" width="80" height="80" style="fill:none;stroke:#333333"/>""").single()
        assertEquals("fill:none;stroke:#333333;fill:#ffcc00;stroke:none", styled.getAttribute("style"))
        // A path that is closed, one that ends where it started, and a box with three sides enclose something.
        assertEquals(1, insides("""<path d="M10 10H100V100Z" fill="none" stroke="#333333"/>""").size)
        assertEquals(1, insides("""<path d="M10 10H100V100L10 10" fill="none" stroke="#333333"/>""").size)
        assertEquals(1, insides("""<path d="M10 10H100V100H10" fill="none" stroke="#333333"/>""").size)
        assertEquals(1, insides("""<polyline points="10,10 100,10 100,100 10,100" fill="none" stroke="#333333"/>""").size)
        // An arrow's curve and its chevron enclose nothing. A path with one of them among its outlines is no inside.
        assertEquals(0, insides("""<path d="M10 80Q80 10 150 80" fill="none" stroke="#333333"/>""").size)
        assertEquals(0, insides("""<path d="M50 155L80 105L110 155" fill="none" stroke="#333333"/>""").size)
        assertEquals(0, insides("""<path d="M10 10H100V100ZM50 155L80 105L110 155" fill="none" stroke="#333333"/>""").size)
        // A part with a fill of its own is drawn by the glyph itself.
        assertEquals(0, insides("""<rect x="40" y="40" width="80" height="80" fill="#ffffff" stroke="#333333"/>""").size)
    }

    @Test
    fun `the insides are shaded, cut to what the glyph paints and sized as the icon is`() {
        val read = glyph("archimate4/icons/glyphs/actor.svg")
        val insides = requireNotNull(read.insides)
        assertEquals(GlyphBox(38.0, 0.0, 84.0, 160.0), read.figure.box)

        val shaded = document(insides.filled("#80deea", GradientVector(0.0, 0.0, 1.0, 0.0), read.figure.box, 349.09090909090907, 160.0))
        assertEquals("38 0 84 160", shaded.getAttribute("viewBox"))
        assertEquals("none", shaded.getAttribute("preserveAspectRatio"))
        assertEquals("349.09090909090907", shaded.getAttribute("width"))
        assertEquals("160", shaded.getAttribute("height"))
        val gradient = children(children(shaded).first()).single()
        assertEquals(listOf("linearGradient", "la-insides-gradient", "0", "0", "1", "0"), listOf(gradient.localName) + listOf("id", "x1", "y1", "x2", "y2").map(gradient::getAttribute))
        assertEquals(listOf("0" to "#80deea", "1" to "#ffffff"), children(gradient).map { it.getAttribute("offset") to it.getAttribute("stop-color") })
        val head = parts(shaded).single { it.localName == "path" }
        assertEquals("url(#la-insides-gradient)", head.getAttribute("fill"))
        assertEquals("fill:url(#la-insides-gradient);stroke:none", head.getAttribute("style"))

        // Without a part to cut to, the insides keep the glyph's view box. A size that is not one is not said.
        val whole = document(insides.filled("#80deea"))
        assertEquals("0 0 160 160", whole.getAttribute("viewBox"))
        assertEquals("16", whole.getAttribute("width"))
        val unsized = document(insides.filled("#80deea", width = 0.0, height = 160.0))
        assertFalse(unsized.hasAttribute("width") || unsized.hasAttribute("height"))
    }

    // ── A glyph as an icon ──────────────────────────────────────────────────

    @Test
    fun `a glyph is drawn as an icon from what it paints, with lines that keep their width`() {
        val figure = glyph("archimate4/icons/glyphs/actor.svg").figure
        assertEquals(GlyphBox(0.0, 0.0, 160.0, 160.0), figure.viewBox)
        assertEquals(GlyphBox(38.0, 0.0, 84.0, 160.0), figure.painted)
        assertEquals(84.0 / 160.0, figure.aspect)

        val icon = document(figure.uriAt(174.54545454545453, 349.09090909090907))
        assertEquals("38 0 84 160", icon.getAttribute("viewBox"))
        assertEquals("none", icon.getAttribute("preserveAspectRatio"))
        assertEquals("174.54545454545453", icon.getAttribute("width"))
        assertEquals("349.09090909090907", icon.getAttribute("height"))
        val drawn = children(icon)
        assertEquals(listOf("style", "path", "line", "line", "polyline"), drawn.map { it.localName })
        assertEquals("*{vector-effect:non-scaling-stroke!important}", drawn.first().textContent)
        // Each size is a document of its own, and a size that is not one is not said.
        assertEquals("160", document(figure.uriAt(349.09090909090907, 160.0)).getAttribute("height"))
        assertEquals("349.09090909090907", document(figure.uriAt(174.54545454545453, 349.09090909090907)).getAttribute("height"))
        val unsized = document(figure.uriAt(Double.NaN, 160.0))
        assertFalse(unsized.hasAttribute("width") || unsized.hasAttribute("height"))
    }

    // ── Where a glyph's text is read from ───────────────────────────────────

    @Test
    fun `a glyph of meta-linked-archi's is read from the jar, and one of a metamodel folder from the folder`() {
        val actor = "${meta}archimate4/icons/glyphs/actor.svg"
        assertEquals(carried("archimate4/icons/glyphs/actor.svg"), SiteIcons().text(actor))
        assertEquals(carried("archimate4/icons/glyphs/actor.svg"), SiteIcons().text("  $actor "))

        val folder = File(requireNotNull(GlyphTest::class.java.getResource("/custom-metamodel/cloudplatform")) { "no folder" }.toURI())
        val icons = SiteIcons(MetamodelFolders.read(listOf(folder)), File(out, "site"))
        assertEquals(File(folder, "icons/glyphs/gateway.svg").readText(), icons.text("https://example.org/cloudplatform/icons/glyphs/gateway.svg"))
        // Another icon under the folder's metamodel may not be published, so it is not asked of the network.
        assertNull(icons.text("https://example.org/cloudplatform/icons/glyphs/missing.svg"))
        assertEquals(carried("archimate4/icons/glyphs/actor.svg"), icons.text(actor))
        // An icon elsewhere is not fetched. It is drawn as it is, from its address.
        assertNull(SiteIcons().text("https://example.org/icons/actor.svg"))
        assertNull(SiteIcons().text("icons/actor.svg"))
    }

    @Test
    fun `a glyph in a data URI is read from it`() {
        val text = svg("""<rect x="40" y="40" width="80" height="80" fill="none" stroke="#333333"/>""")
        val icons = SiteIcons()
        assertEquals(text, icons.text("data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(text.toByteArray())))
        assertEquals(text, icons.text("data:image/svg+xml;charset=utf-8;base64," + Base64.getEncoder().encodeToString(text.toByteArray())))
        assertEquals("<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M1 1 l+2 0\"/></svg>", icons.text("data:image/svg+xml,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22%3E%3Cpath d=%22M1 1 l+2 0%22/%3E%3C/svg%3E"))
        assertNull(icons.text("data:image/png;base64,iVBORw0KGgo="))
        assertNull(icons.text("data:image/svg+xml;base64,not base64"))
        assertNull(icons.text("data:,"))
    }

    // ── An element drawn as its icon ────────────────────────────────────────

    @Test
    fun `an element drawn as its icon has its glyph stretched over its box, filled, with its name under it`() {
        val trig = """
            @prefix arch: <https://meta.linked.archi/core#> . @prefix arch-vis: <https://meta.linked.archi/core-vis#> .
            @prefix am4: <https://meta.linked.archi/archimate4/onto#> . @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @base <https://example.org/la/> .
            <m/graph> {
              <m/model> a arch:Model ; skos:prefLabel "M"@en ; arch:modelConformsToMetamodel <https://meta.linked.archi/archimate4/metamodel#ArchiMate4> .
              <m/element/c> a am4:ApplicationComponent, arch:Element ; skos:prefLabel "Orders"@en ; arch:inModel <m/model> .
              <m/element/a> a am4:BusinessActor, arch:Element ; skos:prefLabel "Customer"@en ; arch:inModel <m/model> .
              <m/view/v> a arch:View, arch:Diagram ; skos:prefLabel "V"@en ; arch:inModel <m/model> .
              <m/style/icon> a arch-vis:Style ; arch-vis:renderingMode arch-vis:IconCentric .
              <m/style/shaded> a arch-vis:Style ; arch-vis:renderingMode arch-vis:IconCentric ; arch-vis:fillColor "#ffcc00" ; arch-vis:gradient arch-vis:GradientLeft ;
                  arch-vis:iconColor "#c62828" .
              <m/style/over> a arch-vis:Style ; arch-vis:renderingMode arch-vis:IconCentric ; arch-vis:textPosition arch-vis:PositionTop ; arch-vis:textAlignment arch-vis:AlignLeft .
              <m/style/own> a arch-vis:Style ; arch-vis:renderingMode arch-vis:IconCentric ; arch-vis:iconSymbol "https://example.org/la/pictures/orders.svg"^^xsd:anyURI .
              <m/view/v#node-c> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/c> ; arch-vis:style <m/style/icon> ;
                  arch-vis:bounds-x "0"^^xsd:double ; arch-vis:bounds-y "0"^^xsd:double ; arch-vis:bounds-w "120"^^xsd:double ; arch-vis:bounds-h "55"^^xsd:double .
              <m/view/v#node-a> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/a> ; arch-vis:style <m/style/shaded> ;
                  arch-vis:bounds-x "200"^^xsd:double ; arch-vis:bounds-y "0"^^xsd:double ; arch-vis:bounds-w "60"^^xsd:double ; arch-vis:bounds-h "120"^^xsd:double .
              <m/view/v#node-over> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/c> ; arch-vis:style <m/style/over> ;
                  arch-vis:bounds-x "0"^^xsd:double ; arch-vis:bounds-y "200"^^xsd:double ; arch-vis:bounds-w "160"^^xsd:double ; arch-vis:bounds-h "80"^^xsd:double .
              <m/view/v#node-own> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/c> ; arch-vis:style <m/style/own> ;
                  arch-vis:bounds-x "0"^^xsd:double ; arch-vis:bounds-y "400"^^xsd:double ; arch-vis:bounds-w "120"^^xsd:double ; arch-vis:bounds-h "55"^^xsd:double .
            }
        """.trimIndent()
        val repo = StaticPublishingTest.repositoryOf(trig)
        try {
            val html = File(out, "icons").also { it.mkdirs() }
            HtmlPageGenerator.generate(repo, StaticPublishingTest.BASE, html, StaticPublishingTest.NS)
            val drawing = File(html, "m/view/v/diagram.svg").readText()
            fun shape(fragment: String) = requireNotNull(Regex("""<g [^>]*id="$fragment"[\s\S]*?</g>""").find(drawing)) { "no $fragment" }.value
            fun images(shape: String) = Regex("""<image class="([\w-]+)"( x="0" y="0" width="[\d.]+" height="[\d.]+"(?: transform="[^"]*")?) href="([^"]*)"[^>]*?( preserveAspectRatio="none"[^>]*)/>""")
                .findAll(shape).map { it.groupValues.drop(1) }.toList()
            assertFalse("data-glyph" in drawing, "the drawing names where the glyph was read")

            // The component in a box of its type's default size. The glyph is 160 units high and the type's default
            // height is 55, so the images are drawn at 55/160 of their size: a line of the glyph is then as wide as in a box.
            val component = shape("node-c")
            assertTrue("""<g class="la-shape la-mode-IconCentric node"""" in component, component.take(200))
            assertTrue("""<rect class="la-icon-container" x="0" y="0" width="120" height="55" fill="none" stroke="none" pointer-events="all"/>""" in component)
            val placed = """ x="0" y="0" width="349.09090909090907" height="160" transform="scale(0.34375)""""
            val (insides, icon) = images(component).also { assertEquals(listOf("la-shape-icon-insides", "la-shape-icon"), it.map { image -> image[0] }) }
            assertEquals(listOf(placed, placed), listOf(insides[1], icon[1]))
            // Both images show what the glyph paints of its view box, and say the size that they are drawn at.
            for (image in listOf(insides, icon)) {
                val root = document(image[2])
                assertEquals(listOf("0 20 160 110", "none", "349.09090909090907", "160"), listOf("viewBox", "preserveAspectRatio", "width", "height").map(root::getAttribute))
            }
            val fills = parts(document(insides[2])).filter { it.hasAttribute("style") }.map { it.getAttribute("fill") }.distinct()
            assertTrue(fills.size == 1 && Regex("#[0-9A-Fa-f]{6}").matches(fills.single()), "the insides are filled in $fills")
            // The name is under the box, in the middle.
            assertTrue("""<text class="la-shape-label" x="60" y="68.35" text-anchor="middle"""" in component, component.takeLast(400))

            // The actor in a tall box, filled in a colour of the placement's own that is shaded, and recoloured.
            val actor = shape("node-a")
            val tall = """ x="0" y="0" width="174.54545454545453" height="349.09090909090907" transform="scale(0.34375)""""
            val (actorInsides, actorIcon) = images(actor)
            assertEquals(listOf(tall, tall), listOf(actorInsides[1], actorIcon[1]))
            val head = parts(document(actorInsides[2])).single { it.localName == "path" }
            assertEquals("url(#la-insides-gradient)", head.getAttribute("fill"))
            assertEquals(listOf("#ffcc00", "#ffffff"), parts(document(actorInsides[2])).filter { it.localName == "stop" }.map { it.getAttribute("stop-color") })
            assertTrue(" filter=\"url(#" in actorIcon[3] && " filter=" !in actorInsides[3], "only the glyph is recoloured: $actorIcon[3]")

            // A text position puts the name over the icon, inside the box.
            assertTrue("""<text class="la-shape-label" x="4" y="13.35" text-anchor="start"""" in shape("node-over"), shape("node-over").takeLast(400))

            // A picture of the placement's own is drawn as it is, over the box, without insides.
            val own = images(shape("node-own")).single()
            assertEquals(listOf("la-shape-icon", """ x="0" y="0" width="120" height="55"""", "https://example.org/la/pictures/orders.svg"), own.take(3))
            assertTrue("data-own-icon=\"true\"" in own[3], own[3])

            // The drawing is high enough for the name under the lowest icon, with the margin of 20 units.
            val (_, y, _, height) = requireNotNull(Regex("""viewBox="(-?[\d.]+) (-?[\d.]+) ([\d.]+) ([\d.]+)"""").find(drawing)) { "no view box" }.destructured
            assertTrue(y.toDouble() + height.toDouble() >= 400 + 55 + 4 + 11 + 20, "the name under the lowest icon is cut off: $y $height")
        } finally { repo.shutDown() }
    }
}
