package archi.linked.rdf2docs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * How the built-in renderer draws a line from the points its view records for it. The boxes *a* and *b* are drawn as
 * rectangles, *a* from (0,0) to (100,60) and *b* from (300,0) to (400,60). The rounded box *r* reaches from (300,200) to
 * (400,260).
 */
class RecordedRoutesTest {

    @TempDir
    lateinit var out: File

    @Test
    fun `a route recorded from outline to outline is drawn as it is, each point once`() {
        // la-gram records routes in this way. An end drawn twice would leave the arrowhead without a direction.
        assertEquals("100,30 300,30", drawn("a", "b", "100,30", "300,30"))
        assertEquals("50,60 50,120 350,120 350,60", drawn("a", "b", "50,60", "50,120", "350,120", "350,60"))
    }

    @Test
    fun `a link to a recorded end leads to it`() {
        val view = page("a", "b", listOf("100,30", "300,30"))
        for (n in 0..1) assertTrue("""class="point" id="link-l-point-$n"""" in view, "no target for #link-l-point-$n")
    }

    @Test
    fun `a recorded point inside a shape is what the line aims at, and the line ends at the outline`() {
        assertEquals("100,30 300,30", drawn("a", "b", "80,30", "320,30"))
        // Aimed at a point off the middle: the line keeps to that point's height.
        assertEquals("100,10 300,10", drawn("a", "b", "80,10", "300,10"))
    }

    @Test
    fun `points between the shapes are bends, and the line runs from middle to middle through them`() {
        assertEquals("100,30 200,30 250,30 300,30", drawn("a", "b", "200,30", "250,30"))
        assertEquals("80,60 200,180 320,60", drawn("a", "b", "200,180"))
        assertEquals("100,30 300,30", drawn("a", "b"))
    }

    @Test
    fun `an end recorded at a rounded corner is moved along the line to the outline`() {
        // (300,200) is the corner of the bounds of r, which the rounded outline does not reach.
        val points = drawn("a", "r", "50,60", "160,60", "300,200").split(' ')
        assertEquals(listOf("50,60", "160,60"), points.dropLast(1))
        val (x, y) = points.last().split(',').map { it.toDouble() }
        assertTrue(x > 300 && x < 310 && y == x - 100, "the line ends at ($x,$y)")
    }

    @Test
    fun `an end recorded on another line stays where it is on that line`() {
        val view = page("a", "b", listOf("100,30", "300,30"), """
            <https://example.org/m/relationship/on> a am:Association ; arch:source <https://example.org/m/element/r> ; arch:target <https://example.org/m/relationship/l> .
            v:link-on a vis:Link ; vis:view <https://example.org/m/view/main> ; vis:archRelationship <https://example.org/m/relationship/on> ;
              vis:source v:node-r ; vis:target v:link-l ; vis:points ( v:p0 v:p1 ) .
            v:p0 a vis:Point ; vis:point-x "350"^^xsd:double ; vis:point-y "200"^^xsd:double .
            v:p1 a vis:Point ; vis:point-x "150"^^xsd:double ; vis:point-y "30"^^xsd:double .
        """)
        assertEquals("350,200 150,30", points(view, "link-on"))
    }

    private fun drawn(source: String, target: String, vararg recorded: String) = points(page(source, target, recorded.toList()), "link-l")

    private fun points(view: String, link: String): String =
        requireNotNull(Regex("""id="$link"[\s\S]*?<polyline class="la-connection" points="([^"]+)"""").find(view)) { "no line for $link" }.groupValues[1]

    /** The page of a view with one line from [source] to [target], for which the view records the points [recorded]. */
    private fun page(source: String, target: String, recorded: List<String>, more: String = ""): String {
        val element = "https://example.org/m/element/"
        val points = recorded.withIndex().joinToString("\n") { (n, at) ->
            val (x, y) = at.split(',')
            "v:link-l-point-$n a vis:Point ; vis:point-x \"$x\"^^xsd:double ; vis:point-y \"$y\"^^xsd:double ."
        }
        val boxes = listOf(Triple("a", "ApplicationComponent", 0 to 0), Triple("b", "ApplicationComponent", 300 to 0), Triple("r", "BusinessProcess", 300 to 200))
            .joinToString("\n") { (name, type, at) ->
                "<$element$name> a am:$type ; skos:prefLabel \"$name\" ; arch:inModel <https://example.org/m/model> .\n" +
                    "v:node-$name a vis:Node ; vis:view <https://example.org/m/view/main> ; vis:archElement <$element$name> ; " +
                    "vis:bounds-x ${at.first}.0 ; vis:bounds-y ${at.second}.0 ; vis:bounds-w 100.0 ; vis:bounds-h 60.0 ."
            }
        val repository = StaticPublishingTest.repositoryOf("""
            @prefix arch: <https://meta.linked.archi/core#> .
            @prefix vis: <https://meta.linked.archi/core-vis#> .
            @prefix am: <https://meta.linked.archi/archimate3/onto#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix v: <https://example.org/m/view/main#> .
            <https://example.org/m/model> a arch:Model ; skos:prefLabel "Routes" ;
              arch:modelConformsToMetamodel <https://meta.linked.archi/archimate3/metamodel#ArchiMate3> .
            <https://example.org/m/view/main> a arch:View, arch:Diagram ; skos:prefLabel "Main" ; arch:inModel <https://example.org/m/model> .
            <https://example.org/m/relationship/l> a am:Serving ; arch:source <$element$source> ; arch:target <$element$target> .
            v:link-l a vis:Link ; vis:view <https://example.org/m/view/main> ; vis:archRelationship <https://example.org/m/relationship/l> ;
              vis:source v:node-$source ; vis:target v:node-$target ; vis:points ( ${recorded.indices.joinToString(" ") { "v:link-l-point-$it" }} ) .
            $boxes
            $points
            $more
        """)
        try {
            val html = File(out, "html").also { it.deleteRecursively(); it.mkdirs() }
            HtmlPageGenerator.generate(repository, "https://example.org/", html, StaticPublishingTest.NS)
            return html.walk().single { it.name == "index.html" && it.parentFile.name == "main" }.readText()
        } finally { repository.shutDown() }
    }
}
