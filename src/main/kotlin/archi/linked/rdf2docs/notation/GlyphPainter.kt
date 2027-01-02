package archi.linked.rdf2docs.notation

import org.w3c.dom.Element
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.FlatteningPathIterator
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Measures what a glyph paints of its view box.
 *
 * la-gram measures it in the browser: it draws the glyph 320 pixels across its longer side and reads the pixels back, so
 * that the caps and joins of the glyph's lines, its transforms and what its view box cuts off count as they are drawn.
 * Java has no SVG renderer, so this draws the glyph in the same way with Java's own 2D graphics. It knows the parts
 * that the notations' glyphs are made of: rectangles, circles, ellipses, lines, polylines, polygons and paths, in groups,
 * with transforms, plain colours, opacity and masks. For a glyph with anything else, such as text, a stylesheet, a clip
 * path or a filter, [paintedBox] returns null, and the glyph is drawn from its whole view box.
 *
 * A browser and Java smooth the edge of a line differently. At the tip of a sharp corner, the last row of pixels can
 * so count as painted in one and not in the other, and the box is then one pixel of the 320 smaller or larger.
 */
internal object GlyphPainter {
    init {
        // rdf2docs shows no window. Without this, Java on macOS puts an icon into the Dock as soon as it draws an image.
        if (System.getProperty("java.awt.headless") == null) System.setProperty("java.awt.headless", "true")
    }

    /** How many pixels a glyph is drawn across the longer side of its view box, to be measured. As in la-gram. */
    private const val MEASURE_SIZE = 320

    /** The opacity, of 255, from which a pixel counts as painted. The faint edge that smoothing leaves does not. */
    private const val PAINTED = 32

    /** How far, in pixels, a straight piece may be from the curve that it stands for when a line is drawn. */
    private const val FLATNESS = 0.002

    /** A glyph with more parts than this is not measured. Each part of a mask counts every time the mask is drawn. */
    private const val MAX_PARTS = 20_000

    /** A glyph with more masked parts than this is not measured, because each one is drawn on two layers of its own. */
    private const val MAX_MASKED = 256

    /** A part of a glyph that this does not draw. The glyph is then not measured. */
    private class NotDrawn(what: String) : Exception(what)

    private val SKIPPED = setOf("title", "desc", "metadata", "script", "defs", "mask", "clipPath", "linearGradient", "radialGradient", "pattern", "marker", "symbol", "filter")
    private val GROUPS = setOf("g", "a")
    private val SHAPES = setOf("rect", "circle", "ellipse", "line", "polyline", "polygon", "path")

    /** A colour to paint with. [known] is false for a colour that this cannot read, which is painted as opaque black. */
    private class Ink(val colour: Color, val known: Boolean = true)

    /** The presentation properties that a part takes from the parts around it. */
    private data class Look(
        val fill: Ink? = Ink(Color.BLACK), val stroke: Ink? = null, val current: Ink = Ink(Color.BLACK),
        val strokeWidth: Double = 1.0, val cap: Int = BasicStroke.CAP_BUTT, val join: Int = BasicStroke.JOIN_MITER, val miterLimit: Double = 4.0,
        val dashes: List<Double>? = null, val dashOffset: Double = 0.0,
        val fillOpacity: Double = 1.0, val strokeOpacity: Double = 1.0, val evenOdd: Boolean = false, val visible: Boolean = true,
        /** The opacity of the groups around the part, multiplied. */
        val opacity: Double = 1.0,
    )

    /** What is drawn on: the image's size, how its pixels map to the glyph's units, and the glyph's masks by id. */
    private class Canvas(val width: Int, val height: Int, val toPixels: AffineTransform, val masks: Map<String, Element>) {
        /** How many parts were drawn so far, and how many of them with a mask. */
        var parts = 0
        var masked = 0
    }

    private fun tidy(n: Double) = Math.round(n * 100) / 100.0

    /**
     * Returns what the glyph under [root] paints of [viewBox], in the glyph's units. Each edge of the box is the edge of
     * a pixel of the image that the glyph is drawn into. Returns null when the glyph paints nothing, or has a part that
     * this does not draw.
     */
    fun paintedBox(root: Element, viewBox: GlyphBox): GlyphBox? = try {
        val scale = MEASURE_SIZE / max(viewBox.width, viewBox.height)
        val width = max(1, (viewBox.width * scale).roundToInt())
        val height = max(1, (viewBox.height * scale).roundToInt())
        val toPixels = AffineTransform.getScaleInstance(width / viewBox.width, height / viewBox.height).apply { translate(-viewBox.x, -viewBox.y) }
        val masks = HashMap<String, Element>()
        fun collect(e: Element) {
            if (e.localName == "mask" && e.hasAttribute("id")) masks.putIfAbsent(e.getAttribute("id"), e)
            childElements(e).forEach(::collect)
        }
        collect(root)
        val canvas = Canvas(width, height, toPixels, masks)
        val image = layer(canvas)
        val g = graphics(image, canvas)
        for (part in childElements(root)) draw(part, lookOf(root, Look()), g, canvas, false)
        g.dispose()

        var left = width; var top = height; var right = -1; var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if ((image.getRGB(x, y) ushr 24) < PAINTED) continue
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
        if (right < 0) null else {
            val across = viewBox.width / width
            val down = viewBox.height / height
            GlyphBox(tidy(viewBox.x + left * across), tidy(viewBox.y + top * down), tidy((right + 1 - left) * across), tidy((bottom + 1 - top) * down))
        }
    } catch (_: NotDrawn) { null } catch (_: RuntimeException) { null }

    private fun layer(canvas: Canvas) = BufferedImage(canvas.width, canvas.height, BufferedImage.TYPE_INT_ARGB)

    private fun graphics(image: BufferedImage, canvas: Canvas): Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        transform(canvas.toPixels)
    }

    /** Draws a part and what is in it. [inMask] says that it is part of a mask, where the colours decide what is cut. */
    private fun draw(part: Element, inherited: Look, g: Graphics2D, canvas: Canvas, inMask: Boolean) {
        // A browser draws nothing for an element of another vocabulary, such as an editor's own notes.
        if (part.namespaceURI != SVG_NS) return
        val name = part.localName
        if (name in SKIPPED) return
        if (name !in GROUPS && name !in SHAPES) throw NotDrawn(name)
        canvas.parts += 1
        if (canvas.parts > MAX_PARTS) throw NotDrawn("too many parts")
        for (unsupported in listOf("clip-path", "filter", "marker-start", "marker-mid", "marker-end")) {
            if (property(part, unsupported).let { it != null && it != "none" }) throw NotDrawn(unsupported)
        }
        val look = lookOf(part, inherited)
        if (property(part, "display") == "none") return

        val mask = property(part, "mask")?.takeIf { it != "none" }
        if (mask != null) {
            canvas.masked += 1
            if (canvas.masked > MAX_MASKED) throw NotDrawn("too many masked parts")
            // The part is drawn on a layer of its own, the mask on another, and the mask then cuts the part's layer.
            val drawnPart = layer(canvas)
            graphics(drawnPart, canvas).also { own -> own.transform = g.transform; drawUnmasked(part, look, own, canvas, inMask); own.dispose() }
            cut(drawnPart, mask, g.transform, canvas)
            val whole = g.transform
            g.transform = AffineTransform()
            g.drawImage(drawnPart, 0, 0, null)
            g.transform = whole
        } else {
            drawUnmasked(part, look, g, canvas, inMask)
        }
    }

    private fun drawUnmasked(part: Element, look: Look, g: Graphics2D, canvas: Canvas, inMask: Boolean) {
        val before = g.transform
        part.attribute("transform")?.let { g.transform(transformOf(it)) }
        if (part.localName in GROUPS) {
            for (child in childElements(part)) draw(child, look, g, canvas, inMask)
        } else if (look.visible) {
            shapeOf(part, look)?.let { shape -> paint(shape, look, g, inMask) }
        }
        g.transform = before
    }

    private fun paint(shape: Shape, look: Look, g: Graphics2D, inMask: Boolean) {
        fun ink(ink: Ink, opacity: Double): Color {
            if (inMask && !ink.known) throw NotDrawn("a colour in a mask")
            val alpha = (ink.colour.alpha * opacity * look.opacity).roundToInt().coerceIn(0, 255)
            return Color(ink.colour.red, ink.colour.green, ink.colour.blue, alpha)
        }
        look.fill?.let { fill ->
            g.color = ink(fill, look.fillOpacity)
            g.fill(shape)
        }
        val stroke = look.stroke
        if (stroke != null && look.strokeWidth > 0) {
            // Dashes that repeat within a tenth of a pixel are drawn as a solid line, which paints the same pixels. Java
            // would make a piece of outline for each dash.
            val dashes = look.dashes?.takeIf { list -> list.isNotEmpty() && list.all { it >= 0 } && list.sum() * pixelsPerUnit(g) >= 0.1 }?.map(Double::toFloat)?.toFloatArray()
            g.stroke = BasicStroke(look.strokeWidth.toFloat(), look.cap, look.join, max(1.0, look.miterLimit).toFloat(), dashes, look.dashOffset.toFloat())
            g.color = ink(stroke, look.strokeOpacity)
            g.draw(flattened(shape, g))
        }
    }

    /**
     * Returns [shape] with its curves as short straight pieces, none more than [FLATNESS] of a pixel from the curve.
     * Java works out the two edges of a curve's line only roughly, and can draw the line a tenth of a pixel too wide,
     * which is enough for one more row of pixels to count as painted. The edges of straight pieces are exact.
     */
    private fun flattened(shape: Shape, g: Graphics2D): Shape =
        Path2D.Double().apply { append(FlatteningPathIterator(shape.getPathIterator(null), FLATNESS / pixelsPerUnit(g), 14), false) }

    /** How many pixels a unit is long where [g] draws now, whatever the transforms of the parts around. */
    private fun pixelsPerUnit(g: Graphics2D): Double = sqrt(abs(g.transform.determinant)).takeIf { it > 0 && it.isFinite() } ?: 1.0

    /**
     * Cuts a layer by a mask: each pixel keeps as much of its opacity as the mask is bright and opaque there. Outside the
     * area that the mask says it covers, nothing is kept.
     */
    private fun cut(drawnPart: BufferedImage, reference: String, transform: AffineTransform, canvas: Canvas) {
        val id = Regex("^url\\(\\s*['\"]?#([^'\")\\s]+)['\"]?\\s*\\)$").find(reference.trim())?.groupValues?.get(1) ?: throw NotDrawn("a mask elsewhere")
        val mask = canvas.masks[id] ?: throw NotDrawn("a mask that is not there")
        val userSpace = mask.attribute("maskUnits") == "userSpaceOnUse"
        if ((mask.attribute("maskContentUnits") ?: "userSpaceOnUse") != "userSpaceOnUse") throw NotDrawn("a mask in the units of a bounding box")
        val alphaOnly = property(mask, "mask-type") == "alpha"

        val drawnMask = layer(canvas)
        graphics(drawnMask, canvas).also { own ->
            own.transform = transform
            // Only a mask in the glyph's own units says an area that is known here. Another mask covers its part anyway.
            val area = listOf("x", "y", "width", "height").map { mask.attribute(it)?.let(::length) }
            if (userSpace && area.all { it != null }) own.clip(Rectangle2D.Double(area[0]!!, area[1]!!, area[2]!!, area[3]!!))
            else if (userSpace) throw NotDrawn("a mask without an area")
            val look = lookOf(mask, Look())
            for (child in childElements(mask)) draw(child, look, own, canvas, true)
            own.dispose()
        }
        for (y in 0 until canvas.height) for (x in 0 until canvas.width) {
            val pixel = drawnPart.getRGB(x, y)
            val alpha = pixel ushr 24
            if (alpha == 0) continue
            val m = drawnMask.getRGB(x, y)
            val opaque = (m ushr 24) / 255.0
            val bright = if (alphaOnly) 1.0 else (0.2125 * ((m shr 16) and 0xff) + 0.7154 * ((m shr 8) and 0xff) + 0.0721 * (m and 0xff)) / 255.0
            drawnPart.setRGB(x, y, ((alpha * opaque * bright).roundToInt() shl 24) or (pixel and 0xffffff))
        }
    }

    // ── Properties ──────────────────────────────────────────────────────────

    /** A presentation property of a part: what its `style` says, else its attribute. Null where it sets none. */
    private fun property(part: Element, name: String): String? {
        val styled = part.attribute("style")?.split(';')?.firstNotNullOfOrNull { declaration ->
            val at = declaration.indexOf(':')
            if (at > 0 && declaration.substring(0, at).trim().equals(name, ignoreCase = true)) declaration.substring(at + 1).trim().removeSuffix("!important").trim() else null
        }
        return (styled ?: part.attribute(name))?.trim()?.takeIf { it.isNotEmpty() && it != "inherit" }
    }

    private fun lookOf(part: Element, inherited: Look): Look {
        var look = inherited
        property(part, "color")?.let { look = look.copy(current = inkOf(it, look.current) ?: look.current) }
        property(part, "fill")?.let { look = look.copy(fill = inkOf(it, look.current)) }
        property(part, "stroke")?.let { look = look.copy(stroke = inkOf(it, look.current)) }
        property(part, "stroke-width")?.let { look = look.copy(strokeWidth = length(it)) }
        property(part, "stroke-linecap")?.let { look = look.copy(cap = when (it) { "round" -> BasicStroke.CAP_ROUND; "square" -> BasicStroke.CAP_SQUARE; else -> BasicStroke.CAP_BUTT }) }
        property(part, "stroke-linejoin")?.let { look = look.copy(join = when (it) { "round" -> BasicStroke.JOIN_ROUND; "bevel" -> BasicStroke.JOIN_BEVEL; else -> BasicStroke.JOIN_MITER }) }
        property(part, "stroke-miterlimit")?.let { look = look.copy(miterLimit = it.toDoubleOrNull() ?: throw NotDrawn("a miter limit")) }
        property(part, "stroke-dasharray")?.let { look = look.copy(dashes = if (it == "none") null else it.split(Regex("[\\s,]+")).filter(String::isNotEmpty).map(::length)) }
        property(part, "stroke-dashoffset")?.let { look = look.copy(dashOffset = length(it)) }
        property(part, "fill-opacity")?.let { look = look.copy(fillOpacity = fraction(it)) }
        property(part, "stroke-opacity")?.let { look = look.copy(strokeOpacity = fraction(it)) }
        property(part, "fill-rule")?.let { look = look.copy(evenOdd = it == "evenodd") }
        property(part, "visibility")?.let { look = look.copy(visible = it == "visible") }
        property(part, "opacity")?.let { look = look.copy(opacity = look.opacity * fraction(it)) }
        return look
    }

    /** A length in the glyph's units: a number, which may end in `px`. Any other unit is not drawn. */
    private fun length(value: String): Double = value.trim().removeSuffix("px").toDoubleOrNull()?.takeIf(Double::isFinite) ?: throw NotDrawn("a length")

    /** An opacity from 0 to 1, as a number or a percentage. */
    private fun fraction(value: String): Double {
        val v = value.trim()
        val n = (if (v.endsWith("%")) v.dropLast(1).toDoubleOrNull()?.div(100) else v.toDoubleOrNull()) ?: throw NotDrawn("an opacity")
        return n.coerceIn(0.0, 1.0)
    }

    private val NAMED = mapOf(
        "black" to Color.BLACK, "white" to Color.WHITE, "red" to Color(255, 0, 0), "green" to Color(0, 128, 0), "blue" to Color(0, 0, 255),
        "yellow" to Color(255, 255, 0), "gray" to Color(128, 128, 128), "grey" to Color(128, 128, 128), "silver" to Color(192, 192, 192),
    )

    /**
     * A paint as what to paint with. Null for `none` and `transparent`, which paint nothing. A gradient, a pattern or a
     * colour that this cannot read is painted, but its colour is not known.
     */
    private fun inkOf(value: String, current: Ink): Ink? {
        val v = value.trim().lowercase()
        if (v == "none" || v == "transparent") return null
        if (v == "currentcolor") return current
        NAMED[v]?.let { return Ink(it) }
        if (v.startsWith("#")) {
            val hex = v.drop(1)
            val digits = when (hex.length) { 3, 4 -> hex.map { "$it$it" }.joinToString(""); 6, 8 -> hex; else -> null }
            val parts = digits?.chunked(2)?.map { it.toIntOrNull(16) }
            if (parts != null && parts.all { it != null }) return Ink(Color(parts[0]!!, parts[1]!!, parts[2]!!, parts.getOrNull(3) ?: 255)).takeIf { it.colour.alpha > 0 }
        }
        Regex("^rgba?\\(\\s*([\\d.]+%?)[\\s,]+([\\d.]+%?)[\\s,]+([\\d.]+%?)(?:[\\s,/]+([\\d.]+%?))?\\s*\\)$").find(v)?.let { m ->
            fun channel(text: String) = (if (text.endsWith("%")) text.dropLast(1).toDouble() * 2.55 else text.toDouble()).roundToInt().coerceIn(0, 255)
            val alpha = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { (fraction(it) * 255).roundToInt() } ?: 255
            return Ink(Color(channel(m.groupValues[1]), channel(m.groupValues[2]), channel(m.groupValues[3]), alpha)).takeIf { alpha > 0 }
        }
        return Ink(Color.BLACK, known = false)
    }

    // ── Geometry ────────────────────────────────────────────────────────────

    private fun transformOf(value: String): AffineTransform {
        val whole = AffineTransform()
        var rest = value.trim()
        val one = Regex("^(matrix|translate|scale|rotate|skewX|skewY)\\s*\\(([^)]*)\\)[\\s,]*")
        while (rest.isNotEmpty()) {
            val found = one.find(rest) ?: throw NotDrawn("a transform")
            val n = found.groupValues[2].trim().split(Regex("[\\s,]+")).filter(String::isNotEmpty).map { it.toDoubleOrNull() ?: throw NotDrawn("a transform") }
            when (found.groupValues[1]) {
                "matrix" -> if (n.size == 6) whole.concatenate(AffineTransform(n[0], n[1], n[2], n[3], n[4], n[5])) else throw NotDrawn("a transform")
                "translate" -> if (n.size in 1..2) whole.translate(n[0], n.getOrElse(1) { 0.0 }) else throw NotDrawn("a transform")
                "scale" -> if (n.size in 1..2) whole.scale(n[0], n.getOrElse(1) { n[0] }) else throw NotDrawn("a transform")
                "rotate" -> when (n.size) {
                    1 -> whole.rotate(Math.toRadians(n[0]))
                    3 -> whole.rotate(Math.toRadians(n[0]), n[1], n[2])
                    else -> throw NotDrawn("a transform")
                }
                "skewX" -> if (n.size == 1) whole.shear(tan(Math.toRadians(n[0])), 0.0) else throw NotDrawn("a transform")
                else -> if (n.size == 1) whole.shear(0.0, tan(Math.toRadians(n[0]))) else throw NotDrawn("a transform")
            }
            rest = rest.substring(found.range.last + 1)
        }
        return whole
    }

    private fun numberOf(part: Element, name: String): Double = part.attribute(name)?.let(::length) ?: 0.0

    /** The shape that a part draws. Null for a part that draws nothing, such as a rectangle without a width. */
    private fun shapeOf(part: Element, look: Look): Shape? = when (part.localName) {
        "rect" -> {
            val w = numberOf(part, "width"); val h = numberOf(part, "height")
            // One radius given stands for both, and neither is more than half the side.
            val rx = part.attribute("rx")?.let(::length); val ry = part.attribute("ry")?.let(::length)
            val roundX = min(rx ?: ry ?: 0.0, w / 2); val roundY = min(ry ?: rx ?: 0.0, h / 2)
            when {
                w <= 0 || h <= 0 -> null
                roundX > 0 && roundY > 0 -> RoundRectangle2D.Double(numberOf(part, "x"), numberOf(part, "y"), w, h, 2 * roundX, 2 * roundY)
                else -> Rectangle2D.Double(numberOf(part, "x"), numberOf(part, "y"), w, h)
            }
        }
        "circle" -> numberOf(part, "r").takeIf { it > 0 }?.let { r -> Ellipse2D.Double(numberOf(part, "cx") - r, numberOf(part, "cy") - r, 2 * r, 2 * r) }
        "ellipse" -> {
            val rx = numberOf(part, "rx"); val ry = numberOf(part, "ry")
            if (rx > 0 && ry > 0) Ellipse2D.Double(numberOf(part, "cx") - rx, numberOf(part, "cy") - ry, 2 * rx, 2 * ry) else null
        }
        "line" -> Line2D.Double(numberOf(part, "x1"), numberOf(part, "y1"), numberOf(part, "x2"), numberOf(part, "y2"))
        "polyline", "polygon" -> {
            val n = part.getAttribute("points").trim().split(Regex("[\\s,]+")).filter(String::isNotEmpty).map { it.toDoubleOrNull() ?: throw NotDrawn("points") }
            if (n.size < 4) null else Path2D.Double(windingOf(look)).apply {
                moveTo(n[0], n[1])
                for (i in 2 until n.size - 1 step 2) lineTo(n[i], n[i + 1])
                if (part.localName == "polygon") closePath()
            }
        }
        else -> pathOf(part.getAttribute("d"), look)
    }

    private fun windingOf(look: Look) = if (look.evenOdd) Path2D.WIND_EVEN_ODD else Path2D.WIND_NON_ZERO

    private val COMMAND = Regex("[\\s,]*([MmLlHhVvCcSsQqTtAaZz])")
    private val VALUE = Regex("[\\s,]*([-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)")
    private val FLAG = Regex("[\\s,]*([01])")
    private val VALUES = mapOf('m' to 2, 'l' to 2, 'h' to 1, 'v' to 1, 'c' to 6, 's' to 4, 'q' to 4, 't' to 2, 'a' to 7, 'z' to 0)

    /** The shape that a path's data draws. Data that does not read is not drawn, so the glyph is not measured. */
    private fun pathOf(data: String, look: Look): Shape? {
        var at = 0
        fun read(pattern: Regex): String? = pattern.matchAt(data, at)?.let { at = it.range.last + 1; it.groupValues[1] }

        val path = Path2D.Double(windingOf(look))
        var x = 0.0; var y = 0.0
        var startX = 0.0; var startY = 0.0
        // The last control point of a curve, which a smooth curve after it mirrors.
        var controlX = 0.0; var controlY = 0.0
        var last = ' '
        var letter = ' '
        var started = false
        while (true) {
            val next = read(COMMAND)
            when {
                next != null -> letter = next[0]
                data.substring(at).all { it.isWhitespace() || it == ',' } -> break
                letter == ' ' || letter == 'z' || letter == 'Z' -> throw NotDrawn("a path")
                letter == 'M' -> letter = 'L'
                letter == 'm' -> letter = 'l'
            }
            val name = letter.lowercaseChar()
            val relative = letter == name
            val n = DoubleArray(VALUES.getValue(name))
            for (i in n.indices) n[i] = read(if (name == 'a' && (i == 3 || i == 4)) FLAG else VALUE)?.toDoubleOrNull() ?: throw NotDrawn("a path")
            if (!started && name != 'm') throw NotDrawn("a path")
            val baseX = if (relative) x else 0.0; val baseY = if (relative) y else 0.0
            when (name) {
                'm' -> { x = baseX + n[0]; y = baseY + n[1]; path.moveTo(x, y); startX = x; startY = y; started = true }
                'l' -> { x = baseX + n[0]; y = baseY + n[1]; path.lineTo(x, y) }
                'h' -> { x = baseX + n[0]; path.lineTo(x, y) }
                'v' -> { y = baseY + n[0]; path.lineTo(x, y) }
                'c' -> {
                    path.curveTo(baseX + n[0], baseY + n[1], baseX + n[2], baseY + n[3], baseX + n[4], baseY + n[5])
                    controlX = baseX + n[2]; controlY = baseY + n[3]; x = baseX + n[4]; y = baseY + n[5]
                }
                's' -> {
                    val firstX = if (last == 'c' || last == 's') 2 * x - controlX else x
                    val firstY = if (last == 'c' || last == 's') 2 * y - controlY else y
                    path.curveTo(firstX, firstY, baseX + n[0], baseY + n[1], baseX + n[2], baseY + n[3])
                    controlX = baseX + n[0]; controlY = baseY + n[1]; x = baseX + n[2]; y = baseY + n[3]
                }
                'q' -> {
                    path.quadTo(baseX + n[0], baseY + n[1], baseX + n[2], baseY + n[3])
                    controlX = baseX + n[0]; controlY = baseY + n[1]; x = baseX + n[2]; y = baseY + n[3]
                }
                't' -> {
                    controlX = if (last == 'q' || last == 't') 2 * x - controlX else x
                    controlY = if (last == 'q' || last == 't') 2 * y - controlY else y
                    path.quadTo(controlX, controlY, baseX + n[0], baseY + n[1])
                    x = baseX + n[0]; y = baseY + n[1]
                }
                'a' -> {
                    arc(path, x, y, n[0], n[1], n[2], n[3] != 0.0, n[4] != 0.0, baseX + n[5], baseY + n[6])
                    x = baseX + n[5]; y = baseY + n[6]
                }
                else -> { path.closePath(); x = startX; y = startY }
            }
            last = name
        }
        return if (started) path else null
    }

    /**
     * Adds an elliptical arc to a path, from the point the path is at to another, as SVG's path data says one: by the
     * two radii, the rotation of the ellipse in degrees and the two flags that choose among the four arcs there are.
     * The centre and the angles are worked out as the SVG specification's implementation notes give them.
     */
    private fun arc(path: Path2D.Double, fromX: Double, fromY: Double, radiusX: Double, radiusY: Double, rotation: Double, large: Boolean, sweep: Boolean, toX: Double, toY: Double) {
        if (fromX == toX && fromY == toY) return
        var rx = abs(radiusX); var ry = abs(radiusY)
        if (rx == 0.0 || ry == 0.0) { path.lineTo(toX, toY); return }
        val phi = Math.toRadians(rotation % 360)
        val cosPhi = cos(phi); val sinPhi = sin(phi)
        // The start point, in the coordinates of the ellipse: its centre between the two points, its axes along x and y.
        val halfX = (fromX - toX) / 2; val halfY = (fromY - toY) / 2
        val x1 = cosPhi * halfX + sinPhi * halfY
        val y1 = -sinPhi * halfX + cosPhi * halfY
        // Radii too small to reach from one point to the other are made just large enough.
        val reach = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry)
        if (reach > 1) { rx *= sqrt(reach); ry *= sqrt(reach) }
        val above = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
        val below = rx * rx * y1 * y1 + ry * ry * x1 * x1
        val factor = (if (large == sweep) -1 else 1) * sqrt(max(0.0, above / below))
        val centreX1 = factor * rx * y1 / ry
        val centreY1 = -factor * ry * x1 / rx
        val centreX = cosPhi * centreX1 - sinPhi * centreY1 + (fromX + toX) / 2
        val centreY = sinPhi * centreX1 + cosPhi * centreY1 + (fromY + toY) / 2
        fun angle(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val between = acos(((ux * vx + uy * vy) / (sqrt(ux * ux + uy * uy) * sqrt(vx * vx + vy * vy))).coerceIn(-1.0, 1.0))
            return if (ux * vy - uy * vx < 0) -between else between
        }
        val start = angle(1.0, 0.0, (x1 - centreX1) / rx, (y1 - centreY1) / ry)
        var extent = angle((x1 - centreX1) / rx, (y1 - centreY1) / ry, (-x1 - centreX1) / rx, (-y1 - centreY1) / ry)
        if (!sweep && extent > 0) extent -= 2 * Math.PI else if (sweep && extent < 0) extent += 2 * Math.PI
        // Java counts an arc's angles the other way round, because it takes y to point up.
        val unrotated = Arc2D.Double(centreX - rx, centreY - ry, 2 * rx, 2 * ry, -Math.toDegrees(start), -Math.toDegrees(extent), Arc2D.OPEN)
        path.append(AffineTransform.getRotateInstance(phi, centreX, centreY).createTransformedShape(unrotated), true)
    }
}
