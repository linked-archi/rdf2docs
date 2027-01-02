package archi.linked.rdf2docs.notation

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import java.io.StringReader
import java.io.StringWriter
import java.util.Base64
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * A glyph drawn as an element's icon (`arch-vis:IconCentric`), ported from la-gram's ui/canvas/glyph-insides.ts.
 *
 * la-gram draws such an element as its notation's glyph, stretched over the element's box. The glyph is drawn from a
 * copy of its document: without the room that the glyph leaves around what it draws, and with its lines keeping their
 * width however the icon is stretched ([GlyphFigure]). Under it lie the glyph's insides, filled in the colour that the
 * element's box would have ([GlyphInsides]).
 *
 * An inside is a part that the glyph leaves unfilled and that encloses something: an actor's head, a component's body
 * and its two tabs. A line, an arrow's curve and its chevron enclose nothing. A part with a fill of its own, such as an
 * arrowhead, is drawn by the glyph itself.
 *
 * Both are images: the glyph's own document, changed, as a `data:` URI. Nothing of the file is written into the
 * drawing's own document: no id, no style and no script. A browser runs no script of an image and loads nothing for it.
 */

internal const val SVG_NS = "http://www.w3.org/2000/svg"

/** What a glyph defines for its parts to use, such as a mask or a clip. It is kept as it is. */
private val DEFINITIONS = setOf("defs", "mask", "clipPath", "pattern", "marker", "symbol", "linearGradient", "radialGradient", "filter")

/** What holds parts. */
private val GROUPS = setOf("g", "a", "switch")

/** The parts that enclose something whatever their geometry. A path or a polyline does so by its outlines ([encloses]). */
private val CLOSED = setOf("rect", "circle", "ellipse", "polygon")

/** Marks a part that is kept as an inside, until it is filled. */
private const val INSIDE = "data-la-inside"

/** A glyph text longer than this many characters is not read: it is drawn as it is. */
private const val MAX_GLYPH_LENGTH = 1_000_000

/** A glyph with parts nested deeper than this is not read. Reading a glyph goes into its groups one call deeper each. */
private const val MAX_GLYPH_DEPTH = 64

/** A part of a glyph's view box, in its units. */
data class GlyphBox(val x: Double, val y: Double, val width: Double, val height: Double) {
    /** The box as the value of a `viewBox` attribute. */
    val text: String get() = "${number(x)} ${number(y)} ${number(width)} ${number(height)}"
}

/** Where a gradient runs, as fractions of a part's bounding box: from the colour at its start to white at its end. */
data class GradientVector(val x1: Double, val y1: Double, val x2: Double, val y2: Double)

/** A glyph that was read: its insides, null when it has none, and how it is drawn as an icon. */
class ReadGlyph(val insides: GlyphInsides?, val figure: GlyphFigure)

/** A number as an attribute value, without rounding: `160`, `349.09090909090907`. */
internal fun number(value: Double): String =
    if (value == Math.rint(value) && abs(value) < 1e15) value.toLong().toString() else value.toString()

/** Whether [width] by [height] is a size that an image can say it has: two numbers above zero. */
private fun isSize(width: Double, height: Double) = width > 0 && height > 0 && width.isFinite() && height.isFinite()

/** A document as a `data:` URI in base64, as the pictures of a view saved as SVG are. */
private fun dataUri(doc: Document): String {
    val factory = TransformerFactory.newInstance().apply { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
    val transformer = factory.newTransformer().apply { setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes") }
    val out = StringWriter()
    transformer.transform(DOMSource(doc), StreamResult(out))
    return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(out.toString().toByteArray(Charsets.UTF_8))
}

/** The elements directly inside [holder], as a list that stays the same while parts are taken away. */
internal fun childElements(holder: Element): List<Element> =
    (0 until holder.childNodes.length).mapNotNull { holder.childNodes.item(it) as? Element }

/** The value of an attribute, or null when the element does not have it. */
internal fun Element.attribute(name: String): String? = if (hasAttribute(name)) getAttribute(name) else null

/** A cache that keeps the entries made last, so that a long run does not keep every size it ever drew. */
private class Kept<V>(private val most: Int) : LinkedHashMap<String, V>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?) = size > most
}

object Glyphs {
    /**
     * Reads a glyph's SVG text. Returns null for what is not SVG, or has neither a view box nor a size. Such a glyph is
     * drawn as it is.
     */
    fun read(svgText: String): ReadGlyph? {
        val whole = parse(svgText) ?: return null
        val viewBox = viewBoxOf(whole.documentElement) ?: return null
        val painted = GlyphPainter.paintedBox(whole.documentElement, viewBox)
        // The insides are made from a document of their own, because making them takes the other parts away.
        return ReadGlyph(insidesOf(parse(svgText) ?: return null), GlyphFigure(whole, viewBox, painted))
    }

    /**
     * Parses SVG text. Returns null for text that is not well-formed, has a document type declaration, or whose root is
     * not an `svg` element in the SVG namespace. A document type is refused because it can name files to read. Returns
     * null as well for text that is longer than [MAX_GLYPH_LENGTH] or nested deeper than [MAX_GLYPH_DEPTH].
     */
    internal fun parse(svgText: String): Document? {
        if (svgText.length > MAX_GLYPH_LENGTH) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            val builder = factory.newDocumentBuilder()
            // Without a handler of its own, the parser prints every fault to the standard error stream.
            builder.setErrorHandler(object : ErrorHandler {
                override fun warning(e: SAXParseException) = Unit
                override fun error(e: SAXParseException) = throw e
                override fun fatalError(e: SAXParseException) = throw e
            })
            val doc = builder.parse(InputSource(StringReader(svgText.removePrefix("\uFEFF"))))
            doc.takeIf { it.documentElement?.localName == "svg" && it.documentElement.namespaceURI == SVG_NS && !nestedDeeperThan(it.documentElement, MAX_GLYPH_DEPTH) }
        } catch (_: Exception) { null }
    }

    /** Whether anything under [root] is nested more than [most] levels deep, with [root] as the first level. */
    private fun nestedDeeperThan(root: Element, most: Int): Boolean {
        var node: Node = root
        var depth = 1
        while (true) {
            if (depth > most) return true
            val child = node.firstChild
            if (child != null) { node = child; depth += 1; continue }
            // Back up to the nearest part that has another part after it.
            while (node.nextSibling == null) {
                if (node === root) return false
                node = node.parentNode ?: return false
                depth -= 1
            }
            if (node === root) return false
            node = node.nextSibling
        }
    }

    /** A glyph's view box: its own, else its width and height from the origin. Null with neither. */
    internal fun viewBoxOf(root: Element): GlyphBox? {
        val values = root.getAttribute("viewBox").trim().split(Regex("[\\s,]+")).map { it.toDoubleOrNull() }
        if (values.size == 4 && values.all { it != null && it.isFinite() } && values[2]!! > 0 && values[3]!! > 0) {
            return GlyphBox(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
        }
        val width = leadingNumber(root.getAttribute("width"))
        val height = leadingNumber(root.getAttribute("height"))
        return if (width != null && height != null && width > 0 && height > 0) GlyphBox(0.0, 0.0, width, height) else null
    }

    /** The number that a length starts with, as JavaScript's `parseFloat` reads it: `16` of `16px`. */
    private fun leadingNumber(value: String): Double? =
        Regex("^\\s*[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?").find(value)?.value?.trim()?.toDoubleOrNull()

    /**
     * The insides of a glyph: every part that the glyph leaves unfilled (`fill="none"`, its own or a group's) and that
     * encloses something, with the glyph's definitions. Every other part is taken out of [doc]. Returns null for a glyph
     * without insides: one that is all lines, or solid.
     */
    private fun insidesOf(doc: Document): GlyphInsides? {
        var insides = 0
        fun keepInsides(holder: Element, inherited: String?) {
            for (part in childElements(holder)) {
                val svg = part.namespaceURI == SVG_NS
                val name = part.localName
                if (svg && name in DEFINITIONS) continue
                val fill = fillOf(part) ?: inherited
                if (svg && name in GROUPS) {
                    keepInsides(part, fill)
                } else if (svg && (fill == "none" || fill == "transparent") && isInside(part)) {
                    part.setAttribute(INSIDE, "")
                    insides += 1
                } else {
                    // An outline, a line, a text, a picture, a script or a stylesheet: the glyph draws it, or nothing does.
                    holder.removeChild(part)
                }
            }
        }
        keepInsides(doc.documentElement, fillOf(doc.documentElement))
        return if (insides > 0) GlyphInsides(doc) else null
    }

    /** A part's own fill: its style's, else its attribute's. Null where it sets none. */
    private fun fillOf(part: Element): String? {
        val styled = part.attribute("style")?.let { Regex("(?:^|;)\\s*fill\\s*:\\s*([^;]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        return (styled ?: part.attribute("fill"))?.trim()
    }

    /** Whether a part that the glyph leaves unfilled encloses something, and so is an inside. */
    private fun isInside(part: Element): Boolean = when (part.localName) {
        in CLOSED -> true
        "path" -> pathOutlines(part.getAttribute("d")).let { !it.isNullOrEmpty() && it.all(::encloses) }
        "polyline" -> polylineOutline(part.getAttribute("points"))?.let(::encloses) ?: false
        else -> false
    }

    /** One outline of a path or a polyline: its ends, the number of its segments and how far it reaches. A path has one for each move. */
    private class Outline(val startX: Double, val startY: Double) {
        var endX = startX; var endY = startY
        var segments = 0
        /** Closed by the path itself, with `Z`. */
        var closed = false
        var minX = startX; var minY = startY; var maxX = startX; var maxY = startY

        fun extend(x: Double, y: Double) {
            segments += 1
            endX = x; endY = y
            minX = min(minX, x); minY = min(minY, y); maxX = max(maxX, x); maxY = max(maxY, y)
        }
    }

    /**
     * Whether an outline encloses something. It does when it is closed, by the path or by ending where it started. It
     * also does when it is a box that is open at one side: three segments or more, with one end straight above or
     * beside the other. An arrow's curve, its chevron and a loop that ends in an arrowhead are none of these.
     */
    private fun encloses(outline: Outline): Boolean {
        if (outline.closed) return true
        val near = max(outline.maxX - outline.minX, outline.maxY - outline.minY) / 200
        val across = abs(outline.endX - outline.startX)
        val down = abs(outline.endY - outline.startY)
        if (outline.segments >= 2 && across <= near && down <= near) return true
        return outline.segments >= 3 && (across <= near || down <= near)
    }

    /** How many values each path command takes. */
    private val PATH_VALUES = mapOf("m" to 2, "l" to 2, "h" to 1, "v" to 1, "c" to 6, "s" to 4, "q" to 4, "t" to 2, "a" to 7, "z" to 0)
    private val COMMAND = Regex("[\\s,]*([MmLlHhVvCcSsQqTtAaZz])")
    private val VALUE = Regex("[\\s,]*([-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)")
    // The two flags of an arc are one digit each, and may be written with nothing between them and what follows.
    private val FLAG = Regex("[\\s,]*([01])")

    /**
     * The outlines that a path's data draws, by where each segment ends. The shapes of its curves are not needed.
     * Returns null for data that does not read as a path's.
     */
    private fun pathOutlines(data: String): List<Outline>? {
        var at = 0
        fun read(pattern: Regex): String? = pattern.matchAt(data, at)?.let { at = it.range.last + 1; it.groupValues[1] }

        val outlines = mutableListOf<Outline>()
        var x = 0.0; var y = 0.0
        var outline: Outline? = null
        var letter = ""
        while (true) {
            val next = read(COMMAND)
            when {
                next != null -> letter = next
                data.substring(at).all { it.isWhitespace() || it == ',' } -> break
                letter == "" || letter == "z" || letter == "Z" -> return null
                // Values with no command of their own repeat the last one. After a move, they are lines.
                letter == "M" -> letter = "L"
                letter == "m" -> letter = "l"
            }
            val name = letter.lowercase()
            val relative = letter == name
            val values = DoubleArray(PATH_VALUES.getValue(name))
            for (i in values.indices) values[i] = read(if (name == "a" && (i == 3 || i == 4)) FLAG else VALUE)?.toDoubleOrNull() ?: return null
            if (name == "z") {
                val closing = outline ?: return null
                closing.closed = true
                x = closing.startX; y = closing.startY
                // What is drawn next, with no move, starts another outline from here.
                outline = null
                continue
            }
            val toX = when (name) { "h" -> (if (relative) x else 0.0) + values[0]; "v" -> x; else -> (if (relative) x else 0.0) + values[values.size - 2] }
            val toY = when (name) { "h" -> y; "v" -> (if (relative) y else 0.0) + values[0]; else -> (if (relative) y else 0.0) + values[values.size - 1] }
            val current = outline
            val drawing = if (name == "m" || current == null) {
                (if (name == "m") Outline(toX, toY) else Outline(x, y)).also { outlines.add(it); outline = it }
            } else current
            if (name != "m") drawing.extend(toX, toY)
            x = toX; y = toY
        }
        return outlines
    }

    /** The outline that a polyline's points draw. Returns null for points that do not read. */
    private fun polylineOutline(points: String): Outline? {
        val values = points.trim().split(Regex("[\\s,]+")).map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
        if (values.size < 4 || values.size % 2 != 0) return null
        val outline = Outline(values[0], values[1])
        for (i in 2 until values.size step 2) outline.extend(values[i], values[i + 1])
        return outline
    }
}

/**
 * A glyph's insides: the parts that the glyph leaves unfilled and that enclose something, in a document of their own.
 * Each fill that is asked for is made once.
 */
class GlyphInsides internal constructor(private val template: Document) {
    private val made = Kept<String>(128)

    /**
     * Returns the insides filled in [fill], as a `data:` URI for an `<image>`. With [gradient], each inside is shaded
     * from the fill to white across its own bounds, as a box with a gradient is.
     *
     * With [crop], the image shows that part of the glyph's view box alone, stretched over the image, as the icon is
     * drawn from ([GlyphFigure.box]), so that the insides lie under the icon's outlines. With [width] and [height], the
     * document says that it is that large, as the icon's does ([GlyphFigure.uriAt]). A size that is not one is not said.
     */
    @Synchronized
    fun filled(fill: String, gradient: GradientVector? = null, crop: GlyphBox? = null, width: Double? = null, height: Double? = null): String {
        val key = "$fill $gradient $crop $width $height"
        made[key]?.let { return it }

        val doc = template.cloneNode(true) as Document
        val root = doc.documentElement
        if (crop != null) {
            root.setAttribute("viewBox", crop.text)
            root.setAttribute("preserveAspectRatio", "none")
        }
        if (width != null && height != null) {
            if (isSize(width, height)) {
                root.setAttribute("width", number(width))
                root.setAttribute("height", number(height))
            } else {
                root.removeAttribute("width")
                root.removeAttribute("height")
            }
        }
        var paint = fill
        if (gradient != null) {
            val id = "la-insides-gradient"
            val shade = doc.createElementNS(SVG_NS, "linearGradient")
            shade.setAttribute("id", id)
            shade.setAttribute("x1", number(gradient.x1)); shade.setAttribute("y1", number(gradient.y1))
            shade.setAttribute("x2", number(gradient.x2)); shade.setAttribute("y2", number(gradient.y2))
            for ((offset, colour) in listOf("0" to fill, "1" to "#ffffff")) {
                val stop = doc.createElementNS(SVG_NS, "stop")
                stop.setAttribute("offset", offset)
                stop.setAttribute("stop-color", colour)
                shade.appendChild(stop)
            }
            val defs = doc.createElementNS(SVG_NS, "defs")
            defs.appendChild(shade)
            root.insertBefore(defs, root.firstChild)
            paint = "url(#$id)"
        }
        fun fillInsides(holder: Element) {
            for (part in childElements(holder)) {
                if (part.hasAttribute(INSIDE)) {
                    part.removeAttribute(INSIDE)
                    part.setAttribute("fill", paint)
                    part.setAttribute("stroke", "none")
                    // The same in its style, after what the style says, so that the style does not paint over the fill.
                    val style = part.attribute("style")?.trim()?.let { if (it.endsWith(";")) it else "$it;" } ?: ""
                    part.setAttribute("style", "${style}fill:$paint;stroke:none")
                }
                fillInsides(part)
            }
        }
        fillInsides(root)
        return dataUri(doc).also { made[key] = it }
    }
}

/**
 * A glyph drawn as an element's icon. It has the glyph's view box, and what the glyph paints of it where that was
 * measured ([GlyphPainter]). [uriAt] gives the glyph's document as a `data:` URI that is drawn from that part alone,
 * without the room that the glyph leaves around what it draws.
 *
 * Its lines keep their width however the icon is stretched. That is SVG's `vector-effect: non-scaling-stroke`, set for
 * every part. A line's width is then counted in the units of the image that the glyph is drawn as. The renderer sizes
 * that image so that a line is as wide as in the glyph drawn whole at its type's default height. A glyph that draws an
 * outline as a filled shape has it stretched with the rest.
 *
 * The document says that it is as large as that image, because a browser keeps the lines' width in the size that a
 * picture says it has. Safari draws a picture at that size and then over the image, where Chrome draws it at the image's
 * size. A glyph says 16 by 16, so in Safari each line would cover most of the icon.
 */
class GlyphFigure internal constructor(template: Document, val viewBox: GlyphBox, val painted: GlyphBox?) {
    /** What the icon is drawn from: what the glyph paints, else its whole view box. */
    val box: GlyphBox get() = painted ?: viewBox

    /** The proportions of the icon as it is drawn, width over height. */
    val aspect: Double get() = box.width / box.height

    /** The glyph's document, ready to be drawn but for its size. */
    private val drawn: Document = (template.cloneNode(true) as Document).also { doc ->
        val root = doc.documentElement
        root.setAttribute("viewBox", box.text)
        root.setAttribute("preserveAspectRatio", "none")
        val lines = doc.createElementNS(SVG_NS, "style")
        lines.textContent = "*{vector-effect:non-scaling-stroke!important}"
        root.insertBefore(lines, root.firstChild)
    }
    private val sized = Kept<String>(64)

    /**
     * Returns the glyph's document as a `data:` URI for an image [width] by [height] in the image's units. The document
     * says that it is that large. A size that is not one is not said.
     */
    @Synchronized
    fun uriAt(width: Double, height: Double): String {
        val key = "$width $height"
        sized[key]?.let { return it }
        val root = drawn.documentElement
        if (isSize(width, height)) {
            root.setAttribute("width", number(width))
            root.setAttribute("height", number(height))
        } else {
            root.removeAttribute("width")
            root.removeAttribute("height")
        }
        return dataUri(drawn).also { sized[key] = it }
    }
}
