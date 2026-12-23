package archi.linked.rdf2docs.notation

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Value

/*
 * The `arch-vis:` visual-notation layer read out of the notation pack, ported from the kernel's
 * `metamodel-manager/notation.ts`, which la-gram draws with:
 *
 *   PresentationContext --arch:usesNotationSet--> NotationSet
 *   NotationSet <--arch-vis:inNotationSet-- VisualNotation
 *   VisualNotation --arch-vis:notationFor--> element or relationship class
 *   VisualNotation --arch-vis:defaultStyle--> Style
 *   VisualNotation --arch:prefVisNotation--> the published picture of the class
 *   VisualNotation --arch-vis:basedOn--> the VisualNotation it takes what it does not say from
 *
 * Read the same way so that a figure looks as la-gram draws it: the same fallbacks, the same defaults.
 */

/** The core shapes (core-vis), which every renderer draws natively. */
val SHAPE_TYPES = listOf("Rectangle", "RoundedRectangle", "Octagon", "Ellipse", "Circle", "Hexagon", "Diamond", "Parallelogram")
val ICON_PLACEMENTS = listOf("TopRight", "TopLeft", "TopCenter", "Center", "BottomCenter")
val RENDERING_MODES = listOf("ShapeWithBadge", "IconCentric", "ShapeOnly")
val LINE_STYLES = listOf("SolidLine", "DashedLine", "DottedLine")
val DECORATIONS = listOf("NoDecoration", "OpenArrowhead", "ClosedArrowhead", "HollowArrowhead", "HollowDiamond", "FilledDiamond", "HalfArrowhead", "CircleDot")

/**
 * A shape a notation declares itself (an `arch-vis:ShapeType` outside core-vis): the core shape to fall back to and
 * its geometry as path templates — SVG path data whose numbers may be `{expressions}` over `w`, `h` and the variables.
 */
data class CustomShape(
    val iri: String,
    val label: String? = null,
    val fallback: String? = null,
    val variables: String? = null,
    val outline: String,
    val details: String? = null,
    val contentBox: String? = null,
    val labelBox: String? = null,
)

/** A label expression as a notation, a style or a presentation context gives it: its text, and the context it is for. */
data class LabelExpression(val expression: String, val context: String? = null)

/** How an element type is drawn: the construction recipe. */
data class VisualStyle(
    val shapeType: String? = null,
    val customShape: CustomShape? = null,
    val fillColor: String? = null,
    val lineColor: String? = null,
    val fontColor: String? = null,
    val iconSymbol: String? = null,
    val iconPlacement: String? = null,
    val renderingMode: String? = null,
    val defaultWidth: Double? = null,
    val defaultHeight: Double? = null,
    val borderStyle: String? = null,
    /** What the style says of the look a placement's own style may set too (core-vis 0.7). */
    val look: Appearance = Appearance.NONE,
    val labelExpressions: List<LabelExpression> = emptyList(),
    val alternatives: List<VisualStyle> = emptyList(),
)

/** How a relationship type is drawn. */
data class RelationshipStyle(
    val lineStyle: String? = null,
    val sourceDecor: String? = null,
    val targetDecor: String? = null,
    val lineColor: String? = null,
    val fontColor: String? = null,
    val labelAnchor: String? = null,
    val nestedEnds: List<String> = emptyList(),
    val lineWidth: Double? = null,
    val fontName: String? = null,
    val fontSize: Double? = null,
    val fontStyle: String? = null,
) {
    fun look() = Appearance(lineColor = lineColor, fontColor = fontColor, lineWidth = lineWidth, fontName = fontName, fontSize = fontSize, fontStyle = fontStyle, labelAnchor = labelAnchor)
}

/**
 * The notation of one concept (element or relationship class). In a set read by [Notation.buildVisualNotations], a
 * descriptor based on another holds its own values only; [NotationStyles] puts in the values of the descriptors it is
 * based on, because which descriptors those are depends on the set a presentation context draws with (the kernel's
 * KD-35).
 */
data class VisualNotation(
    val conceptIri: String,
    val notationSetIri: String,
    val prefVisNotation: String? = null,
    val style: VisualStyle? = null,
    val relationshipStyle: RelationshipStyle? = null,
    /** The descriptor's own IRI. */
    val iri: String? = null,
    /** The descriptor this one is based on (`arch-vis:basedOn`, core-vis 0.12). */
    val basedOnIri: String? = null,
)

/**
 * What one descriptor says itself, as declared: nothing derived from its values, and nothing of the descriptor it is
 * based on. [Notation.drawnFrom] puts a descriptor together with the descriptors it is based on.
 */
data class DeclaredNotation(
    val iri: String,
    /** The class it describes (`arch-vis:notationFor`), when it names one. */
    val conceptIri: String?,
    /** The descriptor it is based on (`arch-vis:basedOn`). */
    val basedOnIri: String?,
    /** Its own picture (`arch:prefVisNotation`). */
    val prefVisNotation: String?,
    /**
     * Its default style's own values. The icon placement a renderer assumes for an icon that names none is not among
     * them, and its other figures and label expressions are kept apart.
     */
    val style: VisualStyle?,
    /** Its other figures (`arch-vis:alternativeStyle`), in the order it gives them. */
    val alternatives: List<VisualStyle>,
    /** What its label says: the descriptor's own expressions, then its default style's. */
    val labelExpressions: List<LabelExpression>,
    /** Its relationship values, on the descriptor itself or in its default style. */
    val relationshipStyle: RelationshipStyle?,
)

/** What a descriptor is drawn with, after the values of the descriptors it is based on are put in. */
data class DrawnNotation(val prefVisNotation: String?, val style: VisualStyle?, val relationshipStyle: RelationshipStyle?)

data class NotationSet(val iri: String, val label: String, val notations: Map<String, VisualNotation>)

object Notation {

    private fun coreShape(iri: String?): String? {
        if (iri == null || !iri.startsWith(NS.VIS)) return null
        return iri.removePrefix(NS.VIS).takeIf { it in SHAPE_TYPES }
    }

    private fun fragment(iri: String?): String? {
        if (iri == null) return null
        return localName(iri).takeIf { it.isNotEmpty() }
    }

    private fun enumOf(value: String?, allowed: List<String>): String? = fragment(value)?.takeIf { it in allowed }

    private fun number(value: String?): Double? = value?.trim()?.toDoubleOrNull()

    /** A notation's own shape as the pack describes it; null for a core shape, or one with no outline to draw. */
    fun readCustomShape(t: Triples, shapeIri: String): CustomShape? {
        if (coreShape(shapeIri) != null) return null
        val s = iri(shapeIri)
        val outline = t.firstString(s, NS.VIS + "outlinePath") ?: return null
        return CustomShape(
            iri = shapeIri,
            label = if (t.objects(s, NS.SKOS + "prefLabel").isNotEmpty()) t.labelOf(shapeIri) else null,
            fallback = coreShape(t.firstString(s, NS.VIS + "fallbackShape")),
            variables = t.firstString(s, NS.VIS + "shapeVariables"),
            outline = outline,
            details = t.firstString(s, NS.VIS + "detailPath"),
            contentBox = t.firstString(s, NS.VIS + "contentBox"),
            labelBox = t.firstString(s, NS.VIS + "labelBox"),
        )
    }

    private fun readShape(t: Triples, style: Resource): Pair<String?, CustomShape?> {
        val term = t.objects(style, NS.VIS + "shapeType").filterIsInstance<IRI>().firstOrNull() ?: return null to null
        coreShape(term.stringValue())?.let { return it to null }
        val custom = readCustomShape(t, term.stringValue())
        val fallback = custom?.fallback ?: coreShape(t.firstString(term, NS.VIS + "fallbackShape"))
        return fallback to custom
    }

    /** Reads an element style as a renderer takes it: what the style node declares, finished by [finished]. */
    private fun extractElementStyle(t: Triples, style: Resource): VisualStyle? = finished(declaredElementStyle(t, style))

    /**
     * Returns declared style values as a renderer takes them: an icon with no placement is placed at the top right.
     * Returns null when the style says nothing but an icon placement, because that draws nothing.
     */
    private fun finished(declared: VisualStyle?): VisualStyle? {
        if (declared == null || declared.copy(iconPlacement = null) == VisualStyle()) return null
        // Fallback rule: an icon without a placement is at the top right.
        return declared.copy(iconPlacement = declared.iconPlacement ?: if (declared.iconSymbol != null) "TopRight" else null)
    }

    /**
     * Reads what a style node says of an element's look, with nothing derived from it. A descriptor based on another
     * takes the other's values wherever it says none (the kernel's KD-35), so a value derived here would hide a value
     * declared there. Returns null when the node says nothing of an element's look.
     */
    private fun declaredElementStyle(t: Triples, style: Resource): VisualStyle? {
        val (shapeType, customShape) = readShape(t, style)
        fun s(key: String) = t.firstString(style, NS.VIS + key)
        val look = Appearance.read(t, style).let {
            // Only the keys core-vis 0.7 lets a notation say of the look.
            Appearance(lineWidth = it.lineWidth, fontName = it.fontName, fontSize = it.fontSize, fontStyle = it.fontStyle,
                textAlignment = it.textAlignment, textPosition = it.textPosition, gradient = it.gradient, iconColor = it.iconColor)
        }
        val result = VisualStyle(
            shapeType = shapeType,
            customShape = customShape,
            fillColor = Appearance.paint(s("fillColor")),
            lineColor = Appearance.paint(s("lineColor")),
            fontColor = Appearance.paint(s("fontColor")),
            iconSymbol = s("iconSymbol"),
            iconPlacement = enumOf(s("iconPlacement"), ICON_PLACEMENTS),
            renderingMode = enumOf(s("renderingMode"), RENDERING_MODES),
            defaultWidth = number(s("defaultWidth")),
            defaultHeight = number(s("defaultHeight")),
            borderStyle = enumOf(s("borderStyle"), LINE_STYLES),
            look = look,
        )
        return if (result == VisualStyle()) null else result
    }

    private fun extractRelationshipStyle(t: Triples, subject: Resource): RelationshipStyle? {
        fun s(key: String) = t.firstString(subject, NS.VIS + key)
        val lineStyle = enumOf(s("lineStyle"), LINE_STYLES)
        val sourceDecor = enumOf(s("sourceDecor"), DECORATIONS)
        val targetDecor = enumOf(s("targetDecor"), DECORATIONS)
        val nestedEnds = t.objects(subject, NS.VIS + "nestedEnd").mapNotNull {
            when (it.stringValue()) { NS.VIS + "SourceEnd" -> "source"; NS.VIS + "TargetEnd" -> "target"; else -> null }
        }.sorted()
        val look = Appearance.read(t, subject)
        val anchor = when (s("labelAnchor")) {
            NS.VIS + "AnchorSource" -> "source"; NS.VIS + "AnchorMiddle" -> "middle"; NS.VIS + "AnchorTarget" -> "target"; else -> null
        }
        val fontColor = Appearance.paint(s("fontColor"))
        if (lineStyle == null && sourceDecor == null && targetDecor == null && nestedEnds.isEmpty() && look.lineWidth == null &&
            look.fontName == null && look.fontSize == null && look.fontStyle == null && fontColor == null && anchor == null) return null
        return RelationshipStyle(lineStyle, sourceDecor, targetDecor, Appearance.paint(s("lineColor")), fontColor, anchor, nestedEnds,
            look.lineWidth, look.fontName, look.fontSize, look.fontStyle)
    }

    /** The label expressions [subject] gives (`arch-vis:labelExpression`), each with the presentation context it is for. */
    fun labelExpressionsOf(t: Triples, subject: Resource): List<LabelExpression> =
        t.objects(subject, NS.VIS + "labelExpression").filterIsInstance<Resource>().mapNotNull { label ->
            val expression = t.firstString(label, NS.VIS + "expression") ?: return@mapNotNull null
            LabelExpression(expression, t.firstString(label, NS.ARCH + "inPresentationContext"))
        }

    /** Of the expressions a place gives, the one for [context], else one for every context. */
    fun labelExpressionIn(expressions: List<LabelExpression>?, context: String?): String? {
        if (expressions.isNullOrEmpty()) return null
        return (if (context != null) expressions.firstOrNull { it.context == context }?.expression else null)
            ?: expressions.firstOrNull { it.context == null }?.expression
    }

    /**
     * Reads one descriptor as declared. Relationship properties are read from the descriptor itself as well as from
     * its default style, because published notation files put them directly on the descriptor.
     */
    private fun readDeclared(t: Triples, notation: IRI): DeclaredNotation {
        // A descriptor is based on a descriptor, so a literal or a blank node names none.
        val basedOn = t.objects(notation, NS.VIS + "basedOn").filterIsInstance<IRI>().firstOrNull()?.stringValue()
        var style: VisualStyle? = null
        var relStyle = extractRelationshipStyle(t, notation)
        val defaults = t.objects(notation, NS.VIS + "defaultStyle").filterIsInstance<Resource>()
        for (d in defaults) {
            style = declaredElementStyle(t, d) ?: style
            relStyle = extractRelationshipStyle(t, d) ?: relStyle
        }
        return DeclaredNotation(
            iri = notation.stringValue(),
            conceptIri = iriOrLiteral(t, notation, NS.VIS + "notationFor"),
            basedOnIri = basedOn,
            prefVisNotation = iriOrLiteral(t, notation, NS.ARCH + "prefVisNotation"),
            style = style,
            alternatives = t.objects(notation, NS.VIS + "alternativeStyle").filterIsInstance<Resource>().mapNotNull { extractElementStyle(t, it) },
            labelExpressions = labelExpressionsOf(t, notation) + defaults.flatMap { labelExpressionsOf(t, it) },
            relationshipStyle = relStyle,
        )
    }

    /**
     * Reads the descriptor [notationIri] as declared, whatever set it is in, or none: a descriptor may be based on one
     * in a set that is not consulted. Returns null when the pack says nothing of it, because its document is not loaded.
     */
    fun readDeclaredNotation(t: Triples, notationIri: String): DeclaredNotation? {
        val subject = iri(notationIri)
        if (!t.model.contains(subject, null, null)) return null
        return readDeclared(t, subject)
    }

    /**
     * Returns what a descriptor is drawn with: its own declared values over those of the descriptors it is based on
     * (`arch-vis:basedOn`, core-vis 0.12; the kernel's KD-35). [layers] are the descriptor itself and then the
     * descriptors it is based on, the nearest first. A descriptor based on nothing is a single layer.
     *
     * - The default style is put together value by value: each value comes from the nearest layer that declares it.
     *   A shape is one value, its core shape and its own templates together. The icon placement for an icon with none
     *   is derived from the values put together, not from each layer's.
     * - The label expressions are put together by [labelExpressionsAlong].
     * - The alternative styles and the picture come from the nearest layer that has any.
     * - The relationship style is put together value by value. Its nested ends count as one value.
     */
    fun drawnFrom(layers: List<DeclaredNotation>): DrawnNotation {
        var style = finished(elementStylesAsOne(layers.map { it.style }))
        val alternatives = layers.firstOrNull { it.alternatives.isNotEmpty() }?.alternatives.orEmpty()
        if (style != null && alternatives.isNotEmpty()) style = style.copy(alternatives = alternatives)
        val expressions = labelExpressionsAlong(layers.map { it.labelExpressions })
        if (expressions.isNotEmpty()) style = (style ?: VisualStyle()).copy(labelExpressions = expressions)
        return DrawnNotation(
            prefVisNotation = layers.firstNotNullOfOrNull { it.prefVisNotation },
            style = style,
            relationshipStyle = relationshipStylesAsOne(layers.map { it.relationshipStyle }),
        )
    }

    /**
     * Returns element styles put together as one, the nearest first: each value comes from the nearest style that
     * declares it. A shape is one value, so a core shape named over a notation's own shape drops that shape's templates.
     */
    private fun elementStylesAsOne(styles: List<VisualStyle?>): VisualStyle? {
        val declared = styles.filterNotNull()
        if (declared.size <= 1) return declared.firstOrNull()
        var merged = VisualStyle()
        for (style in declared.asReversed()) {
            val shaped = style.shapeType != null || style.customShape != null
            merged = VisualStyle(
                shapeType = if (shaped) style.shapeType else merged.shapeType,
                customShape = if (shaped) style.customShape else merged.customShape,
                fillColor = style.fillColor ?: merged.fillColor,
                lineColor = style.lineColor ?: merged.lineColor,
                fontColor = style.fontColor ?: merged.fontColor,
                iconSymbol = style.iconSymbol ?: merged.iconSymbol,
                iconPlacement = style.iconPlacement ?: merged.iconPlacement,
                renderingMode = style.renderingMode ?: merged.renderingMode,
                defaultWidth = style.defaultWidth ?: merged.defaultWidth,
                defaultHeight = style.defaultHeight ?: merged.defaultHeight,
                borderStyle = style.borderStyle ?: merged.borderStyle,
                look = merged.look.overlay(style.look),
            )
        }
        return merged
    }

    /** Returns relationship styles put together as one, the nearest first, as [elementStylesAsOne] does. */
    private fun relationshipStylesAsOne(styles: List<RelationshipStyle?>): RelationshipStyle? {
        val declared = styles.filterNotNull()
        if (declared.size <= 1) return declared.firstOrNull()
        var merged = RelationshipStyle()
        for (style in declared.asReversed()) {
            merged = RelationshipStyle(
                lineStyle = style.lineStyle ?: merged.lineStyle,
                sourceDecor = style.sourceDecor ?: merged.sourceDecor,
                targetDecor = style.targetDecor ?: merged.targetDecor,
                lineColor = style.lineColor ?: merged.lineColor,
                fontColor = style.fontColor ?: merged.fontColor,
                labelAnchor = style.labelAnchor ?: merged.labelAnchor,
                nestedEnds = style.nestedEnds.ifEmpty { merged.nestedEnds },
                lineWidth = style.lineWidth ?: merged.lineWidth,
                fontName = style.fontName ?: merged.fontName,
                fontSize = style.fontSize ?: merged.fontSize,
                fontStyle = style.fontStyle ?: merged.fontStyle,
            )
        }
        return merged
    }

    /**
     * Returns the label expressions of a descriptor and of the descriptors it is based on, the nearest first, as one
     * list that [labelExpressionIn] reads in core-vis's order: the nearest layer's expression for the context shown,
     * then its expression for every context, then the next layer's the same way. An expression for every context
     * therefore ends the list, because it answers every context and nothing after it is reached. An expression for one
     * context hides the expressions of farther layers for that context.
     */
    fun labelExpressionsAlong(layers: List<List<LabelExpression>>): List<LabelExpression> {
        var under = emptyList<LabelExpression>()
        for (own in layers.asReversed()) {
            if (own.isEmpty()) continue
            if (own.any { it.context == null }) {
                under = own
                continue
            }
            val said = own.mapTo(HashSet()) { it.context }
            under = own + under.filter { it.context == null || it.context !in said }
        }
        return under
    }

    /**
     * Reads the notation set with the given IRI. Each descriptor holds what it declares itself. A descriptor based on
     * another names it in [VisualNotation.basedOnIri], and [NotationStyles] puts in the other's values, because which
     * descriptor gives them depends on the set a presentation context draws with (the kernel's KD-35). Returns null
     * when the set has no descriptors.
     */
    fun buildVisualNotations(t: Triples, setIri: String): NotationSet? {
        val notations = linkedMapOf<String, VisualNotation>()
        for (notation in t.subjects(NS.VIS + "inNotationSet", iri(setIri))) {
            if (notation !is IRI) continue
            val declared = readDeclared(t, notation)
            val concept = declared.conceptIri ?: continue
            val drawn = drawnFrom(listOf(declared))
            notations[concept] = VisualNotation(concept, setIri, drawn.prefVisNotation, drawn.style, drawn.relationshipStyle, declared.iri, declared.basedOnIri)
        }
        if (notations.isEmpty()) return null
        return NotationSet(setIri, t.labelOf(setIri), notations)
    }

    private fun iriOrLiteral(t: Triples, subject: Resource, predicate: String): String? {
        val objects = t.objects(subject, predicate)
        return (objects.firstOrNull { it is IRI } ?: objects.firstOrNull { it is Literal })?.stringValue()
    }

    /** The marker symbol published for each decoration: `arch-vis:decorSymbol` on core-vis's decoration individuals. */
    fun decorationSymbols(t: Triples): Map<String, String> {
        val symbols = linkedMapOf<String, String>()
        for (subject in t.subjectsOfType(NS.VIS + "Decoration")) {
            if (subject !is IRI || !subject.stringValue().startsWith(NS.VIS)) continue
            val decoration = subject.stringValue().removePrefix(NS.VIS).takeIf { it in DECORATIONS && it != "NoDecoration" } ?: continue
            t.firstString(subject, NS.VIS + "decorSymbol")?.let { symbols[decoration] = it }
        }
        return symbols
    }

    /** The set a presentation context asks for (`arch:usesNotationSet`), or null when it names none. */
    fun notationSetForContext(t: Triples, contextIri: String): String? =
        t.objects(iri(contextIri), NS.ARCH + "usesNotationSet").filterIsInstance<IRI>().firstOrNull()?.stringValue()

    /**
     * The rendering mode actually used, after the notation guide's fallbacks: absent is `ShapeWithBadge`; a badge
     * without an icon is `ShapeOnly`; `IconCentric` without an icon is `ShapeOnly`.
     */
    fun effectiveRenderingMode(style: VisualStyle?): String {
        val declared = style?.renderingMode ?: "ShapeWithBadge"
        val hasIcon = !style?.iconSymbol.isNullOrBlank()
        return when {
            declared == "ShapeOnly" -> "ShapeOnly"
            declared == "IconCentric" -> if (hasIcon) "IconCentric" else "ShapeOnly"
            else -> if (hasIcon) "ShapeWithBadge" else "ShapeOnly"
        }
    }

    /** Whether a value is a resource, for reading a style that may be a blank node. */
    internal fun isResource(value: Value?) = value is Resource
}
