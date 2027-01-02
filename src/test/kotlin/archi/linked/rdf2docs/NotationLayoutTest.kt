package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.BadgeBox
import archi.linked.rdf2docs.notation.CutCorners
import archi.linked.rdf2docs.notation.Defaults
import archi.linked.rdf2docs.notation.LabelLayout
import archi.linked.rdf2docs.notation.Shapes
import archi.linked.rdf2docs.notation.WrappedText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where the built-in renderer puts a glyph and a name in a shape, which is where la-gram 0.7.0 puts them. */
class NotationLayoutTest {

    @TempDir
    lateinit var out: File

    private val long = "The customer onboarding and know-your-customer verification service of the retail bank"

    private fun cutCorners(width: Double, height: Double, badgeAtTop: Boolean = false) =
        Shapes.shapeLayout("Octagon", null, width, height).cutCorners!!.copy(badgeAtTop = badgeAtTop)

    /** The left and the right end of each line of a label, with the top and the bottom of the line. */
    private fun lineBoxes(layout: LabelLayout, fontSize: Double = Defaults.FONT_SIZE): List<List<Double>> =
        layout.lines.mapIndexed { i, line ->
            val width = Shapes.textWidth(line, fontSize)
            val top = layout.y - fontSize * 0.85 + i * layout.lineHeight
            val left = when (layout.anchor) { "start" -> layout.x; "end" -> layout.x - width; else -> layout.x - width / 2 }
            listOf(left, left + width, top, top + layout.lineHeight)
        }

    @Test
    fun `a glyph in a corner is 14 units wide and 4 units from the sides`() {
        assertEquals(BadgeBox(4.0, 4.0, 14.0), Shapes.badgeBox("TopLeft", 120.0, 60.0))
        assertEquals(BadgeBox(102.0, 4.0, 14.0), Shapes.badgeBox("TopRight", 120.0, 60.0))
        assertEquals(Shapes.badgeBox("TopRight", 120.0, 60.0), Shapes.badgeBox(null, 120.0, 60.0))
        for (placement in listOf("TopCenter", "Center", "BottomCenter")) assertEquals(53.0, Shapes.badgeBox(placement, 120.0, 60.0).x, placement)
        // A shape smaller than the glyph makes the glyph smaller.
        assertEquals(10.0, Shapes.badgeBox("TopRight", 12.0, 10.0).size)
    }

    @Test
    fun `a glyph in the cut corner of an octagon is moved in, clear of the slope`() {
        // The numbers are la-gram's for the same shapes: as far from the top as from the side.
        assertEquals(BadgeBox(97.0, 9.0, 14.0), Shapes.badgeBox("TopRight", 120.0, 55.0, corners = cutCorners(120.0, 55.0)))
        assertEquals(BadgeBox(9.0, 9.0, 14.0), Shapes.badgeBox("TopLeft", 120.0, 55.0, corners = cutCorners(120.0, 55.0)))
        // With something drawn inside the octagon, the glyph stays at the top edge, beside the name.
        assertEquals(BadgeBox(267.0, 4.0, 14.0), Shapes.badgeBox("TopRight", 320.0, 160.0, corners = cutCorners(320.0, 160.0, badgeAtTop = true)))

        for (atTop in listOf(false, true)) {
            for ((w, h) in listOf(40.0 to 20.0, 120.0 to 55.0, 150.0 to 64.0, 150.0 to 120.0, 90.0 to 300.0, 600.0 to 400.0)) {
                val corners = cutCorners(w, h, atTop)
                val right = Shapes.badgeBox("TopRight", w, h, corners = corners)
                val left = Shapes.badgeBox("TopLeft", w, h, corners = corners)
                // How far a corner of the glyph is from the slope, which runs at 45 degrees.
                assertTrue((w - (right.x + right.size) + right.y - corners.cut) / sqrt(2.0) >= 2, "right, $w by $h, at the top: $atTop")
                assertTrue((left.x + left.y - corners.cut) / sqrt(2.0) >= 2, "left, $w by $h, at the top: $atTop")
                for (n in listOf(right.x, right.y, left.x, left.y)) assertEquals(Math.rint(n), n, "$w by $h: not on a whole unit")
            }
        }

        // A cut too small to reach the glyph leaves it where it is in a rectangle, and so does a place outside the corners.
        assertEquals(Shapes.badgeBox("TopRight", 60.0, 20.0), Shapes.badgeBox("TopRight", 60.0, 20.0, corners = cutCorners(60.0, 20.0)))
        for (placement in listOf("TopCenter", "Center", "BottomCenter")) {
            assertEquals(Shapes.badgeBox(placement, 150.0, 120.0), Shapes.badgeBox(placement, 150.0, 120.0, corners = cutCorners(150.0, 120.0)), placement)
        }
    }

    @Test
    fun `a name that is cut short ends in an ellipsis`() {
        val lines = Shapes.wrapLabel("one two three four five six seven eight", 30.0, 11.0, 2)
        assertEquals(2, lines.size)
        // 30 units hold four characters by the estimate, and the ellipsis is one of them.
        assertTrue(lines[1].endsWith(Defaults.ELLIPSIS) && lines[1].length <= 4, "$lines")
        assertTrue(Shapes.wrapLines("one two three four five six seven eight", 30.0, 11.0, 2).truncated)
        // A text that fits keeps every line and gets no ellipsis.
        assertEquals(WrappedText(listOf("Payment Service"), false), Shapes.wrapLines("Payment Service", 120.0))
        assertEquals(WrappedText(listOf("a", "b", "c"), false), Shapes.wrapLines("a\nb\nc", 120.0, 11.0, 3))
        assertEquals(WrappedText(emptyList(), false), Shapes.wrapLines("  ", 120.0))
        // Letters with accents count as one character each.
        assertEquals(listOf("Señor", "Nuñez…"), Shapes.wrapLabel("Señor Nuñez Ibáñez", 40.0, 11.0, 2))
    }

    @Test
    fun `a shape shows as many lines of its name as it holds, and three under it`() {
        assertEquals(3, Shapes.labelLinesHeld(55.0))
        assertEquals(3, Shapes.labelLinesHeld(20.0))
        assertEquals(7, Shapes.labelLinesHeld(112.0))
        assertEquals(3, Shapes.labelLinesHeld(112.0, 11.0, "Center"))
        assertEquals(6, Shapes.labelLinesHeld(200.0, 11.0, "Center"))
        assertEquals(6, Shapes.labelLinesHeld(112.0, 11.0, "BottomCenter"))

        val usual = Shapes.labelLayout(long, 120.0, 55.0)
        assertEquals(3, usual.lines.size)
        assertTrue(usual.truncated && usual.lines[2].endsWith(Defaults.ELLIPSIS), "${usual.lines}")
        val taller = Shapes.labelLayout(long, 120.0, 80.0)
        assertEquals(Shapes.labelLinesHeld(80.0), taller.lines.size)
        assertTrue(taller.lines.size > 3)
        val tall = Shapes.labelLayout(long, 120.0, 120.0)
        assertFalse(tall.truncated)
        assertEquals(long, tall.lines.joinToString(" "))
        // Under the shape, the most is three lines, however tall the shape is.
        assertEquals(3, Shapes.labelLayout(long, 120.0, 200.0, outside = true).lines.size)
        assertEquals(3, Shapes.labelLayout(long, 15.0, 200.0, outside = true).lines.size)
    }

    @Test
    fun `a name stays between the slanted sides of a parallelogram`() {
        val width = 150.0; val height = 60.0
        val sides = Shapes.shapeLayout("Parallelogram", null, width, height).sides!!
        // The sides slant by a fifth of the width: the left side is 30 units in at the top, the right side at the bottom.
        assertEquals(30.0 to 0.0, sides.insetAt(0.0))
        assertEquals(0.0 to 30.0, sides.insetAt(height))
        // The least distance from a line to a slanted side. It is negative if the line runs over the side.
        fun clearance(layout: LabelLayout) = lineBoxes(layout).minOf { (left, right, top, bottom) ->
            min(left - 30 * (1 - top / height), width - 30 * bottom / height - right)
        }

        // By the estimate the name fits one line of the box, which is wider than the parallelogram in it.
        val name = "Woolly mammoth who hums"
        val inBox = Shapes.labelLayout(name, width, height)
        assertEquals(listOf(name), inBox.lines)
        assertTrue(clearance(inBox) < 0, "the name is inside the parallelogram as it is laid out in its box")
        val inside = Shapes.labelLayout(name, width, height, sides = sides)
        assertTrue(inside.lines.size > 1 && !inside.truncated, "${inside.lines}")
        assertEquals(name, inside.lines.joinToString(" "))

        val places: List<(String) -> LabelLayout> = listOf(
            { Shapes.labelLayout(it, width, height, sides = sides) },
            { Shapes.labelLayout(it, width, height, position = "top", sides = sides) },
            { Shapes.labelLayout(it, width, height, position = "bottom", sides = sides) },
            { Shapes.labelLayout(it, width, height, align = "left", sides = sides) },
            { Shapes.labelLayout(it, width, height, align = "right", sides = sides) },
            { Shapes.labelLayout(it, width, height, align = "left", position = "bottom", sides = sides) },
            { Shapes.labelLayout(it, width, height, badgePlacement = "TopRight", sides = sides) },
            { Shapes.labelLayout(it, width, height, badgePlacement = "BottomCenter", sides = sides) },
        )
        for ((i, place) in places.withIndex()) {
            for (text in listOf("Snow globe", name, "A bicycle with a bell, a basket and seven gears for Emma")) {
                assertTrue(clearance(place(text)) >= 3, "place $i, $text: ${place(text)}")
            }
        }
        // A short name is where it is in a rectangle.
        assertEquals(Shapes.labelLayout("Snow globe", width, height), Shapes.labelLayout("Snow globe", width, height, sides = sides))
    }

    @Test
    fun `a name between the sides of a hexagon or an ellipse is wrapped to shorter lines`() {
        for (type in listOf("Hexagon", "Ellipse")) {
            val sides = Shapes.shapeLayout(type, null, 100.0, 40.0).sides!!
            assertTrue(sides.narrows, type)
            val layout = Shapes.labelLayout("Improve customer satisfaction now", 100.0, 40.0, sides = sides)
            // Every line is inside the outline at the top and at the bottom of its letters.
            for ((left, right, top, _) in lineBoxes(layout)) {
                val upper = sides.insetAt(top + 0.1 * 11); val lower = sides.insetAt(top + 1.05 * 11)
                assertTrue(left >= max(upper.first, lower.first) - 0.01 && right <= 100 - max(upper.second, lower.second) + 0.01, "$type: ${layout.lines}")
            }
        }
        assertNull(Shapes.shapeLayout("Rectangle", null, 100.0, 40.0).sides)
        assertNull(Shapes.shapeLayout("Octagon", null, 100.0, 40.0).sides)
    }

    @Test
    fun `a name in an octagon keeps clear of the glyph and of the cut corners`() {
        // The least distance from a line to a slope, to a side of the shape, or to a glyph that the line is beside.
        fun clearance(layout: LabelLayout, width: Double, height: Double, placement: String?): Double {
            val corners = cutCorners(width, height)
            val badge = placement?.let { Shapes.badgeBox(it, width, height, corners = corners) }
            return lineBoxes(layout).minOfOrNull { (left, right, top, bottom) ->
                val slope = maxOf(0.0, corners.cut - top, bottom - (height - corners.cut))
                val beside = badge != null && top < badge.y + badge.size && bottom > badge.y
                listOfNotNull(
                    left - slope, width - slope - right,
                    if (beside && placement == "TopRight") badge!!.x - right else null,
                    if (beside && placement == "TopLeft") left - badge!!.x - badge.size else null,
                ).min()
            } ?: Double.MAX_VALUE
        }

        // The corners of an octagon are cut by a quarter of its shorter side. No other shape has cut corners.
        assertEquals(CutCorners(15.0, 60.0), Shapes.shapeLayout("Octagon", null, 150.0, 60.0).cutCorners)
        assertNull(Shapes.shapeLayout("Hexagon", null, 150.0, 60.0).cutCorners)
        // A name that is clear of the glyph and the corners is where it is in a rectangle.
        assertEquals(Shapes.labelLayout("Trust", 120.0, 55.0, badgePlacement = "TopRight"),
            Shapes.labelLayout("Trust", 120.0, 55.0, badgePlacement = "TopRight", cutCorners = cutCorners(120.0, 55.0)))
        // A name that the glyph is in the way of is moved aside, away from the glyph. How wide the name is depends on the
        // font that Java measures in, so the test says the direction only.
        val usual = Shapes.labelLayout("Sustainability", 120.0, 55.0, badgePlacement = "TopRight")
        val moved = Shapes.labelLayout("Sustainability", 120.0, 55.0, badgePlacement = "TopRight", cutCorners = cutCorners(120.0, 55.0))
        assertTrue(moved.x <= usual.x && moved.y == usual.y, "$moved")
        assertTrue(Shapes.labelLayout("Sustainability", 120.0, 55.0, badgePlacement = "TopLeft", cutCorners = cutCorners(120.0, 55.0)).x >= usual.x)

        data class Place(val badge: String? = "TopRight", val align: String? = null, val position: String? = null)
        val places = listOf(Place(), Place(position = "top"), Place(position = "bottom"), Place(align = "left"), Place(align = "right"),
            Place(align = "left", position = "top"), Place(badge = "TopLeft"), Place(badge = null))
        for (place in places) {
            for ((w, h) in listOf(120.0 to 55.0, 150.0 to 64.0, 150.0 to 120.0, 240.0 to 200.0)) {
                for (name in listOf("Trust", "Sustainability", "Fewer second deliveries", "The customer is told the day before when the parcel will arrive")) {
                    val layout = Shapes.labelLayout(name, w, h, badgePlacement = place.badge, align = place.align, position = place.position, cutCorners = cutCorners(w, h))
                    assertTrue(clearance(layout, w, h, place.badge) >= 3, "$name, $w by $h, $place: $layout")
                }
            }
        }
    }

    @Test
    fun `a view's octagon is drawn with its glyph inside it, and a name under a junction is inside the drawing`() {
        val trig = """
            @prefix arch: <https://meta.linked.archi/core#> . @prefix arch-vis: <https://meta.linked.archi/core-vis#> .
            @prefix am4: <https://meta.linked.archi/archimate4/onto#> . @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @base <https://example.org/la/> .
            <m/graph> {
              <m/model> a arch:Model ; skos:prefLabel "M"@en ; arch:modelConformsToMetamodel <https://meta.linked.archi/archimate4/metamodel#ArchiMate4> .
              <m/element/s> a am4:Stakeholder, arch:Element ; skos:prefLabel "Sustainability"@en ; arch:inModel <m/model> .
              <m/element/c> a am4:ApplicationComponent, arch:Element ; arch:inModel <m/model> ;
                  skos:prefLabel "The customer onboarding and know-your-customer verification service of the retail bank"@en .
              <m/element/j> a am4:AndJunction, arch:Element ; skos:prefLabel "Every one of them"@en ; arch:inModel <m/model> .
              <m/view/v> a arch:View, arch:Diagram ; skos:prefLabel "V"@en ; arch:inModel <m/model> .
              <m/view/v#node-s> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/s> ;
                  arch-vis:bounds-x "0"^^xsd:double ; arch-vis:bounds-y "0"^^xsd:double ; arch-vis:bounds-w "120"^^xsd:double ; arch-vis:bounds-h "55"^^xsd:double .
              <m/view/v#node-c> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/c> ;
                  arch-vis:bounds-x "0"^^xsd:double ; arch-vis:bounds-y "80"^^xsd:double ; arch-vis:bounds-w "120"^^xsd:double ; arch-vis:bounds-h "55"^^xsd:double .
              <m/view/v#node-j> a arch-vis:ArchNode ; arch-vis:view <m/view/v> ; arch-vis:archElement <m/element/j> ;
                  arch-vis:bounds-x "200"^^xsd:double ; arch-vis:bounds-y "160"^^xsd:double ; arch-vis:bounds-w "14"^^xsd:double ; arch-vis:bounds-h "14"^^xsd:double .
            }
        """.trimIndent()
        val repo = StaticPublishingTest.repositoryOf(trig)
        try {
            val html = File(out, "look").also { it.mkdirs() }
            HtmlPageGenerator.generate(repo, StaticPublishingTest.BASE, html, StaticPublishingTest.NS)
            val drawing = File(html, "m/view/v/diagram.svg").readText()
            fun shape(fragment: String) = requireNotNull(Regex("""<g [^>]*id="$fragment"[\s\S]*?</g>""").find(drawing)) { "no $fragment" }.value

            // The stakeholder's glyph is clear of the cut corner, and its name ends 4 units before the glyph.
            val stakeholder = shape("node-s")
            assertTrue("<image class=\"la-shape-badge\" x=\"97\" y=\"9\" width=\"14\" height=\"14\"" in stakeholder, stakeholder)
            val nameAt = requireNotNull(Regex("""<text class="la-shape-label" x="([\d.]+)"""").find(stakeholder)) { "no name" }.groupValues[1].toDouble()
            assertTrue(nameAt + Shapes.textWidth("Sustainability") / 2 <= 93.01, "the name runs under the glyph: $nameAt")
            // A glyph in a rectangle is 14 units wide in its corner, and a name that is cut short says so.
            val component = shape("node-c")
            assertTrue("<image class=\"la-shape-badge\" x=\"102\" y=\"4\" width=\"14\" height=\"14\"" in component, component)
            assertEquals(3, Regex("<tspan").findAll(component).count())
            assertTrue("${Defaults.ELLIPSIS}</tspan></text>" in component, component)
            // The junction's name is under it. The drawing is made wide and high enough for the name: the name's box is as
            // wide as a default shape, centred under the junction, and the margin is 20 units.
            assertTrue("Every one of them" in shape("node-j"))
            val (x, y, w, h) = requireNotNull(Regex("""viewBox="(-?[\d.]+) (-?[\d.]+) ([\d.]+) ([\d.]+)"""").find(drawing)) { "no view box" }.destructured
            assertEquals(-20.0, x.toDouble()); assertEquals(-20.0, y.toDouble())
            assertEquals(207.0 + 60 + 20, x.toDouble() + w.toDouble())
            assertTrue(y.toDouble() + h.toDouble() > 174 + 4 + 11 + 20, "the name under the junction is cut off: $y $h")
        } finally { repo.shutDown() }
    }
}
