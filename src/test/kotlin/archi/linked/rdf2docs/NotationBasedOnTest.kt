package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.LabelExpression
import archi.linked.rdf2docs.notation.Notation
import archi.linked.rdf2docs.notation.NotationPack
import archi.linked.rdf2docs.notation.NotationStyles
import archi.linked.rdf2docs.notation.RelationshipStyle
import archi.linked.rdf2docs.notation.Triples
import archi.linked.rdf2docs.notation.VisualStyle
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.StringReader

/**
 * A descriptor based on another (`arch-vis:basedOn` on an `arch-vis:VisualNotation`, core-vis 0.12): a tailoring's
 * specializations, each with a descriptor that says only what differs from its parent type's, drawn with the standard
 * set and with a presentation context's own set. The cases of the kernel's `notation-based-on.test.ts`, so that a type
 * looks in rdf2docs as la-gram draws it.
 */
class NotationBasedOnTest {
    private val lang = "https://example.org/lang#"
    private val std = "https://example.org/lang/notation#"
    private val ctx = "https://example.org/lang/contexts#"
    private val ex = "https://example.org/tailoring#"
    private val img = "https://example.org/img/"

    private val standard = "${std}Standard"
    private val own = "${ex}Own"
    private val board = "${ex}Board"

    private val stereotype = "«{type}»\n{name}"
    private val componentGlyph = "https://example.org/glyphs/component.svg"
    private val edgeGlyph = "https://example.org/glyphs/edge.svg"

    private val prefixes = """
        @prefix owl:      <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs:     <http://www.w3.org/2000/01/rdf-schema#> .
        @prefix xsd:      <http://www.w3.org/2001/XMLSchema#> .
        @prefix arch:     <https://meta.linked.archi/core#> .
        @prefix arch-vis: <https://meta.linked.archi/core-vis#> .
        @prefix lang:     <$lang> .
        @prefix std:      <$std> .
        @prefix ctx:      <$ctx> .
        @prefix ex:       <$ex> .
        @prefix img:      <$img> .
    """.trimIndent()

    private val fixture = prefixes + "\n" + """
        # The language: a component, and its standard notation.
        lang:Component a owl:Class ; rdfs:subClassOf arch:Element .
        lang:Flow a owl:Class ; rdfs:subClassOf arch:QualifiedRelationship .

        std:Standard a arch-vis:NotationSet .
        std:ComponentNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor lang:Component ;
          arch-vis:inNotationSet std:Standard ;
          arch:prefVisNotation img:component.svg ;
          arch-vis:defaultStyle [
            arch-vis:shapeType     arch-vis:Rectangle ;
            arch-vis:fillColor     "#AFFFFF" ;
            arch-vis:lineColor     "#000000" ;
            arch-vis:renderingMode arch-vis:ShapeWithBadge ;
            arch-vis:iconSymbol    "$componentGlyph"^^xsd:anyURI ;
            arch-vis:iconPlacement arch-vis:TopLeft ;
            arch-vis:defaultWidth  "120.0"^^xsd:double ;
            arch-vis:defaultHeight "55.0"^^xsd:double
          ] ;
          arch-vis:alternativeStyle [ arch-vis:shapeType arch-vis:RoundedRectangle ] .
        std:FlowNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor lang:Flow ;
          arch-vis:inNotationSet std:Standard ;
          arch-vis:lineStyle arch-vis:DashedLine ;
          arch-vis:targetDecor arch-vis:ClosedArrowhead ;
          arch-vis:nestedEnd arch-vis:TargetEnd .

        # The tailoring: kinds of component, each a subclass of its parent.
        ex:Microservice a owl:Class ; rdfs:subClassOf lang:Component .
        ex:EdgeService a owl:Class ; rdfs:subClassOf ex:Microservice .
        # Nothing of its own: it inherits an edge service's look.
        ex:Gateway a owl:Class ; rdfs:subClassOf ex:EdgeService .
        ex:StrongFlow a owl:Class ; rdfs:subClassOf lang:Flow .

        ex:Own a arch-vis:NotationSet .
        ex:MicroserviceNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor ex:Microservice ;
          arch-vis:inNotationSet ex:Own ;
          arch-vis:basedOn std:ComponentNotation ;
          arch-vis:labelExpression [ arch-vis:expression "«{type}»\n{name}" ] .
        ex:EdgeServiceNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor ex:EdgeService ;
          arch-vis:inNotationSet ex:Own ;
          arch-vis:basedOn ex:MicroserviceNotation ;
          arch-vis:defaultStyle [
            arch-vis:fillColor  "#D2F5F5" ;
            arch-vis:iconSymbol "$edgeGlyph"^^xsd:anyURI
          ] ;
          arch-vis:labelExpression [ arch:inPresentationContext ctx:Executive ; arch-vis:expression "{name}" ] .
        ex:StrongFlowNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor ex:StrongFlow ;
          arch-vis:inNotationSet ex:Own ;
          arch-vis:basedOn std:FlowNotation ;
          arch-vis:lineWidth 3 ;
          arch-vis:sourceDecor arch-vis:CircleDot .

        # The board's set: the standard component, in grey.
        ex:Board a arch-vis:NotationSet .
        ex:BoardComponentNotation a arch-vis:VisualNotation ;
          arch-vis:notationFor lang:Component ;
          arch-vis:inNotationSet ex:Board ;
          arch-vis:basedOn std:ComponentNotation ;
          arch-vis:defaultStyle [ arch-vis:fillColor "#E8EAED" ; arch-vis:lineColor "#5F6368" ] .
    """.trimIndent()

    private fun parse(turtle: String): Model = Rio.parse(StringReader(turtle), "", RDFFormat.TURTLE)

    /**
     * Returns the notation lookup over [turtle], whose metamodels have [sets] as their default notation sets, in that
     * order. The first set is the active set and the others are the fallback layers. With [activeSet], a presentation
     * context that names it makes it the active set, and every one of [sets] is a fallback layer.
     */
    private fun stylesOver(turtle: String, sets: List<String>, activeSet: String? = null): NotationStyles {
        val manifests = sets.withIndex().joinToString("\n") { (i, set) -> "ex:Metamodel$i a arch:Metamodel ; arch:notationSet <$set> ." }
        val context = activeSet?.let { "ex:Context arch:usesNotationSet <$it> ." }.orEmpty()
        val pack = NotationPack.of(parse("$turtle\n$manifests\n$context"), sets.indices.map { "${ex}Metamodel$it" })
        return pack.styles(activeSet?.let { "${ex}Context" })
    }

    /** Drawn with the standard set, the tailoring's own a fallback layer, as a loaded tailoring is. */
    private fun standardStyles() = stylesOver(fixture, listOf(standard, own))

    /** Drawn for the board: its set active, the standard set and the tailoring's the fallback layers. */
    private fun boardStyles() = stylesOver(fixture, listOf(standard, own), activeSet = board)

    /** Checks that [style] is the standard component's look, with the values the arguments give in place of its own. */
    private fun assertComponentLook(style: VisualStyle?, fill: String = "#AFFFFF", line: String = "#000000", glyph: String = componentGlyph) {
        assertNotNull(style)
        style!!
        assertEquals("Rectangle", style.shapeType)
        assertEquals(fill, style.fillColor)
        assertEquals(line, style.lineColor)
        assertEquals("ShapeWithBadge", style.renderingMode)
        assertEquals(glyph, style.iconSymbol)
        assertEquals("TopLeft", style.iconPlacement)
        assertEquals(120.0, style.defaultWidth)
        assertEquals(55.0, style.defaultHeight)
    }

    @Test
    fun `a set read from the graph holds a based-on descriptor's own values and names the descriptor it is based on`() {
        val t = Triples(parse(fixture))
        val ownSet = Notation.buildVisualNotations(t, own)!!
        val microservice = ownSet.notations.getValue("${ex}Microservice")
        assertEquals("${ex}MicroserviceNotation", microservice.iri)
        assertEquals("${std}ComponentNotation", microservice.basedOnIri)
        assertEquals(listOf(LabelExpression(stereotype)), microservice.style?.labelExpressions)
        assertNull(microservice.style?.fillColor)
        assertEquals("#D2F5F5", ownSet.notations["${ex}EdgeService"]?.style?.fillColor)

        val standardSet = Notation.buildVisualNotations(t, standard)!!
        assertEquals("${std}ComponentNotation", standardSet.notations["${lang}Component"]?.iri)
        assertNull(standardSet.notations["${lang}Component"]?.basedOnIri)
    }

    @Test
    fun `a specialization is drawn with its parent's look where its descriptor says nothing`() {
        val resolved = standardStyles().resolve("${ex}Microservice")
        // Found as before: the tailoring's own descriptor of the class itself, in a fallback layer.
        assertEquals("fallback", resolved.source)
        assertEquals("${ex}MicroserviceNotation", resolved.notation?.iri)
        assertEquals(own, resolved.notation?.notationSetIri)
        assertComponentLook(resolved.notation?.style)
        // Its own: the stereotype above the name, in every context.
        assertEquals(listOf(LabelExpression(stereotype)), resolved.notation?.style?.labelExpressions)
        // Its parent's other figures, since it gives none.
        assertEquals(listOf("RoundedRectangle"), resolved.notation?.style?.alternatives?.map { it.shapeType })
    }

    @Test
    fun `values are taken one by one, the nearest first, through a descriptor based on another`() {
        val resolved = standardStyles().resolve("${ex}EdgeService")
        // Its own fill and glyph, and the glyph's place its parent's parent gives, not the place assumed for a glyph
        // that names none.
        assertComponentLook(resolved.notation?.style, fill = "#D2F5F5", glyph = edgeGlyph)
        val expressions = resolved.notation?.style?.labelExpressions
        // Its own label for a context comes before the label it takes; elsewhere the label it takes.
        assertEquals("{name}", Notation.labelExpressionIn(expressions, "${ctx}Executive"))
        assertEquals(stereotype, Notation.labelExpressionIn(expressions, "${ctx}Architect"))
        assertEquals(stereotype, Notation.labelExpressionIn(expressions, null))
    }

    @Test
    fun `a class with nothing of its own takes the look its nearest superclass is drawn with`() {
        val resolved = standardStyles().resolve("${ex}Gateway")
        assertEquals("fallback-superclass", resolved.source)
        assertEquals("${ex}EdgeService", resolved.notation?.conceptIri)
        assertEquals(own, resolved.notation?.notationSetIri)
        // The picture of the descriptor it inherits: the one taken, since no descriptor on the way has its own.
        assertEquals("${img}component.svg", resolved.prefVisNotation)
        assertComponentLook(resolved.notation?.style, fill = "#D2F5F5", glyph = edgeGlyph)
        assertEquals(stereotype, Notation.labelExpressionIn(resolved.notation?.style?.labelExpressions, "${ctx}Architect"))
    }

    @Test
    fun `the active set's descriptor of the parent stands in for the one named`() {
        // The board's set has a descriptor of a component: a microservice is grey there, as a component is, with its label.
        val microservice = boardStyles().resolve("${ex}Microservice")
        assertEquals("fallback", microservice.source)
        assertEquals(own, microservice.notation?.notationSetIri)
        assertComponentLook(microservice.notation?.style, fill = "#E8EAED", line = "#5F6368")
        assertEquals(listOf(LabelExpression(stereotype)), microservice.notation?.style?.labelExpressions)

        // An edge service the same, with its own fill and glyph.
        val edge = boardStyles().resolve("${ex}EdgeService")
        assertComponentLook(edge.notation?.style, fill = "#D2F5F5", line = "#5F6368", glyph = edgeGlyph)
    }

    @Test
    fun `the active set's own descriptor is followed to the one it names, and no descriptor is taken twice`() {
        // The board's component is based on the standard one, of the same concept: the stand-in for it is itself.
        val resolved = boardStyles().resolve("${lang}Component")
        assertEquals("active", resolved.source)
        assertEquals(board, resolved.notation?.notationSetIri)
        assertComponentLook(resolved.notation?.style, fill = "#E8EAED", line = "#5F6368")
    }

    @Test
    fun `a ring of descriptors ends where it closes`() {
        val ring = prefixes + "\n" + """
            ex:A a owl:Class ; rdfs:subClassOf arch:Element .
            ex:B a owl:Class ; rdfs:subClassOf arch:Element .
            ex:Ring a arch-vis:NotationSet .
            ex:ANotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:A ; arch-vis:inNotationSet ex:Ring ;
              arch-vis:basedOn ex:BNotation ; arch-vis:defaultStyle [ arch-vis:fillColor "#AAAAAA" ] .
            ex:BNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:B ; arch-vis:inNotationSet ex:Ring ;
              arch-vis:basedOn ex:ANotation ; arch-vis:defaultStyle [ arch-vis:fillColor "#BBBBBB" ; arch-vis:lineColor "#111111" ] .
            ex:SelfNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:Self ; arch-vis:inNotationSet ex:Ring ;
              arch-vis:basedOn ex:SelfNotation ; arch-vis:defaultStyle [ arch-vis:fillColor "#CCCCCC" ] .
        """.trimIndent()
        val styles = stylesOver(ring, listOf("${ex}Ring"))
        assertEquals("#AAAAAA", styles.styleFor("${ex}A")?.fillColor)
        assertEquals("#111111", styles.styleFor("${ex}A")?.lineColor)
        assertEquals("#BBBBBB", styles.styleFor("${ex}B")?.fillColor)
        assertEquals("#111111", styles.styleFor("${ex}B")?.lineColor)
        assertEquals("#CCCCCC", styles.styleFor("${ex}Self")?.fillColor)
    }

    @Test
    fun `a descriptor based on one that is not loaded is drawn with its own values`() {
        val alone = prefixes + "\n" + """
            ex:Microservice a owl:Class ; rdfs:subClassOf lang:Component .
            ex:Own a arch-vis:NotationSet .
            ex:MicroserviceNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:Microservice ; arch-vis:inNotationSet ex:Own ;
              arch-vis:basedOn std:ComponentNotation ;
              arch-vis:defaultStyle [ arch-vis:fillColor "#D2F5F5" ] ;
              arch-vis:labelExpression [ arch-vis:expression "«{type}»\n{name}" ] .
        """.trimIndent()
        val resolved = stylesOver(alone, listOf(own)).resolve("${ex}Microservice")
        assertEquals("active", resolved.source)
        assertEquals("#D2F5F5", resolved.notation?.style?.fillColor)
        assertEquals(listOf(LabelExpression(stereotype)), resolved.notation?.style?.labelExpressions)
        assertNull(resolved.notation?.style?.shapeType)
    }

    @Test
    fun `a descriptor may be based on one in a set that is not consulted`() {
        // Only the tailoring's set is consulted: the descriptor it names is read where the pack has it.
        val resolved = stylesOver(fixture, listOf(own)).resolve("${ex}Microservice")
        assertEquals("active", resolved.source)
        assertComponentLook(resolved.notation?.style)
    }

    @Test
    fun `a relationship's look is put together value by value too`() {
        val resolved = standardStyles().resolve("${ex}StrongFlow")
        assertEquals("fallback", resolved.source)
        assertEquals(
            // Its own line width and source end, and its parent's line style, target end and nested end.
            RelationshipStyle(lineStyle = "DashedLine", sourceDecor = "CircleDot", targetDecor = "ClosedArrowhead", nestedEnds = listOf("target"), lineWidth = 3.0),
            resolved.notation?.relationshipStyle,
        )
    }

    /** Resolves `ex:Kind`, whose descriptor is based on `ex:BaseNotation`, each written as given. */
    private fun drawn(own: String, base: String, classExtra: String = ""): NotationStyles.Resolved {
        val g = prefixes + "\n" + """
            ex:Base a owl:Class ; rdfs:subClassOf arch:Element .
            ex:Kind a owl:Class ; rdfs:subClassOf ex:Base $classExtra .
            ex:Set a arch-vis:NotationSet .
            ex:BaseNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:Base ; arch-vis:inNotationSet ex:Set $base .
            ex:KindNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:Kind ; arch-vis:inNotationSet ex:Set ;
              arch-vis:basedOn ex:BaseNotation $own .
        """.trimIndent()
        return stylesOver(g, listOf("${ex}Set")).resolve("${ex}Kind")
    }

    @Test
    fun `the picture is the descriptor's own, then the class's own, then the one it takes`() {
        val pictured = """; arch:prefVisNotation img:base.svg ; arch-vis:defaultStyle [ arch-vis:fillColor "#FFFFFF" ]"""
        assertEquals("${img}kind.svg", drawn("; arch:prefVisNotation img:kind.svg", pictured, "; arch:prefVisNotation img:class.svg").prefVisNotation)
        // What is published for the class itself comes before what its descriptor takes.
        assertEquals("${img}class.svg", drawn("", pictured, "; arch:prefVisNotation img:class.svg").prefVisNotation)
        assertEquals("${img}base.svg", drawn("", pictured).prefVisNotation)
        assertNull(drawn("", """; arch-vis:defaultStyle [ arch-vis:fillColor "#FFFFFF" ]""").prefVisNotation)
    }

    @Test
    fun `a glyph with no place is placed at the top right after the values are put together`() {
        // No descriptor on the way names a place: top right, as for any glyph.
        val none = drawn(
            """; arch-vis:defaultStyle [ arch-vis:iconSymbol "https://example.org/glyphs/kind.svg"^^xsd:anyURI ]""",
            """; arch-vis:defaultStyle [ arch-vis:fillColor "#FFFFFF" ]""",
        ).notation?.style
        assertEquals("#FFFFFF", none?.fillColor)
        assertEquals("https://example.org/glyphs/kind.svg", none?.iconSymbol)
        assertEquals("TopRight", none?.iconPlacement)
        // A place of its own for the glyph it takes.
        val moved = drawn(
            "; arch-vis:defaultStyle [ arch-vis:iconPlacement arch-vis:BottomCenter ]",
            """; arch-vis:defaultStyle [ arch-vis:iconSymbol "https://example.org/glyphs/base.svg"^^xsd:anyURI ; arch-vis:iconPlacement arch-vis:TopLeft ]""",
        ).notation?.style
        assertEquals("https://example.org/glyphs/base.svg", moved?.iconSymbol)
        assertEquals("BottomCenter", moved?.iconPlacement)
    }

    @Test
    fun `a shape is taken whole, so a core shape of its own drops the other's templates`() {
        val base = """; arch-vis:defaultStyle [ arch-vis:shapeType ex:Cylinder ; arch-vis:fillColor "#FFFFFF" ] .
            ex:Cylinder a arch-vis:ShapeType ; arch-vis:fallbackShape arch-vis:Ellipse ; arch-vis:outlinePath "M0 0 H{w} V{h} H0 Z""""
        val taken = drawn("", base).notation?.style
        assertEquals("Ellipse", taken?.shapeType)
        assertEquals("${ex}Cylinder", taken?.customShape?.iri)
        val ownShape = drawn("; arch-vis:defaultStyle [ arch-vis:shapeType arch-vis:Hexagon ]", base).notation?.style
        assertEquals("Hexagon", ownShape?.shapeType)
        assertEquals("#FFFFFF", ownShape?.fillColor)
        assertNull(ownShape?.customShape)
    }

    @Test
    fun `its own other figures and nested ends are kept in place of the ones it would take`() {
        val figures = drawn(
            "; arch-vis:alternativeStyle [ arch-vis:shapeType arch-vis:Circle ]",
            """; arch-vis:defaultStyle [ arch-vis:fillColor "#FFFFFF" ] ; arch-vis:alternativeStyle [ arch-vis:shapeType arch-vis:Diamond ]""",
        )
        assertEquals(listOf("Circle"), figures.notation?.style?.alternatives?.map { it.shapeType })
        val ends = drawn("; arch-vis:nestedEnd arch-vis:SourceEnd", "; arch-vis:lineStyle arch-vis:DottedLine ; arch-vis:nestedEnd arch-vis:TargetEnd")
        assertEquals(RelationshipStyle(lineStyle = "DottedLine", nestedEnds = listOf("source")), ends.notation?.relationshipStyle)
    }

    @Test
    fun `a style that names only where its icon goes draws nothing, unless it takes the rest`() {
        val alone = prefixes + "\n" + """
            ex:Kind a owl:Class ; rdfs:subClassOf arch:Element .
            ex:Set a arch-vis:NotationSet .
            ex:KindNotation a arch-vis:VisualNotation ; arch-vis:notationFor ex:Kind ; arch-vis:inNotationSet ex:Set ;
              arch-vis:defaultStyle [ arch-vis:iconPlacement arch-vis:TopLeft ] .
        """.trimIndent()
        assertNull(stylesOver(alone, listOf("${ex}Set")).resolve("${ex}Kind").notation?.style)
    }

    private fun every(expression: String) = LabelExpression(expression)
    private fun forContext(expression: String, context: String) = LabelExpression(expression, context)
    private fun pick(layers: List<List<LabelExpression>>, context: String? = null) =
        Notation.labelExpressionIn(Notation.labelExpressionsAlong(layers), context)

    @Test
    fun `a descriptor's own label for every context is read before the other's for the context shown`() {
        val layers = listOf(listOf(every("own")), listOf(forContext("base for a", "a"), every("base")))
        assertEquals("own", pick(layers, "a"))
        assertEquals("own", pick(layers, "b"))
        assertEquals("own", pick(layers))
    }

    @Test
    fun `a descriptor's own label for the context shown is read, then the other's the same way`() {
        val layers = listOf(listOf(forContext("own for a", "a")), listOf(forContext("base for a", "a"), forContext("base for b", "b"), every("base")))
        assertEquals("own for a", pick(layers, "a"))
        assertEquals("base for b", pick(layers, "b"))
        assertEquals("base", pick(layers, "c"))
        assertEquals("base", pick(layers))
    }

    @Test
    fun `labels go on through a descriptor that says nothing, the nearest first`() {
        val layers = listOf(emptyList(), listOf(forContext("middle for a", "a")), listOf(forContext("far for a", "a"), forContext("far for b", "b")))
        assertEquals("middle for a", pick(layers, "a"))
        assertEquals("far for b", pick(layers, "b"))
        assertNull(pick(layers, "c"))
        assertEquals(emptyList<LabelExpression>(), Notation.labelExpressionsAlong(emptyList()))
    }
}
