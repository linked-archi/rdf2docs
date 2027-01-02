package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.Defaults
import archi.linked.rdf2docs.notation.IconResolver
import archi.linked.rdf2docs.notation.NS
import archi.linked.rdf2docs.notation.NotationPack
import archi.linked.rdf2docs.notation.NotationStyles
import archi.linked.rdf2docs.notation.Published
import archi.linked.rdf2docs.notation.Shapes
import archi.linked.rdf2docs.notation.Triples
import archi.linked.rdf2docs.notation.TypeGroup
import archi.linked.rdf2docs.notation.VisualStyle
import archi.linked.rdf2docs.notation.localName
import archi.linked.rdf2docs.notation.xml
import archi.linked.rdf2docs.notation.MetamodelFolders
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * The files every page shares, in `_assets/` at the site's root: the style sheet and scripts, the libraries the
 * graph, SPARQL and RDF pages run (vendored, so that the site works offline and from disk), and the data the pages
 * read. The published notation's icons are not among them: the pages show them where meta.linked.archi publishes
 * them. The icons of metamodels given with `--metamodels` are copied into `_assets/metamodels/` ([SiteIcons]).
 *
 * `_assets` starts with an underscore so that it cannot be the directory of a resource: DD-41 mints no IRI whose
 * first segment under the base does.
 */
object SiteAssets {
    const val DIR = "_assets"

    private val STATIC = listOf(
        "site/style.css" to "style.css",
        "site/js/site.js" to "$DIR/js/site.js",
        "site/js/tree.js" to "$DIR/js/tree.js",
        "site/js/tree-filter.js" to "$DIR/js/tree-filter.js",
        "site/js/diagram-viewport.js" to "$DIR/js/diagram-viewport.js",
        "site/js/diagram.js" to "$DIR/js/diagram.js",
        "site/js/graph.js" to "$DIR/js/graph.js",
        "site/js/graph.css" to "$DIR/js/graph.css",
        "site/js/sparql.js" to "$DIR/js/sparql.js",
        "site/js/rdf.js" to "$DIR/js/rdf.js",
        "site/vendor/d3-7.9.0.min.js" to "$DIR/vendor/d3-7.9.0.min.js",
        "site/vendor/cytoscape-3.34.3.min.js" to "$DIR/vendor/cytoscape-3.34.3.min.js",
        "site/vendor/oxigraph-0.5.11.js" to "$DIR/vendor/oxigraph-0.5.11.js",
        "site/vendor/oxigraph-0.5.11-wasm.js" to "$DIR/vendor/oxigraph-0.5.11-wasm.js",
        "site/vendor/LICENSES.md" to "$DIR/vendor/LICENSES.md",
    )

    /** Copies the shared files into [outputDir]. */
    fun copyStatic(outputDir: File) {
        for ((resource, target) in STATIC) {
            val stream = SiteAssets::class.java.classLoader.getResourceAsStream(resource) ?: error("missing resource $resource")
            val file = File(outputDir, target)
            file.parentFile.mkdirs()
            stream.use { input -> file.outputStream().use { input.copyTo(it) } }
        }
    }

    /** A JavaScript string literal of [s], safe inside a `<script>` element. */
    fun js(s: String): String {
        val sb = StringBuilder(s.length + 16).append('"')
        for (c in s) when (c) {
            '\\' -> sb.append("\\\\"); '"' -> sb.append("\\\""); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            '<' -> sb.append("\\u003c"); '>' -> sb.append("\\u003e"); '&' -> sb.append("\\u0026")
            ' ' -> sb.append("\\u2028"); ' ' -> sb.append("\\u2029")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    /**
     * Removes the images an earlier run copied from its `--metamodels` folders into [outputDir], the site's root. A run
     * copies again the ones it shows, so a site generated again carries no image of a folder no longer given. A
     * symbolic link in their place is removed, never followed.
     */
    fun removeMetamodelCopies(outputDir: File) {
        val copies = File(outputDir, "$DIR/metamodels").toPath()
        if (!Files.exists(copies, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(copies, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Writes `_assets/data/{name}.js`, setting `window.{variable}` to [json]: a classic script, so it loads from disk too. */
    fun writeData(outputDir: File, name: String, variable: String, json: String) {
        val file = File(outputDir, "$DIR/data/$name.js")
        file.parentFile.mkdirs()
        file.writeText("window.$variable = $json;\n")
    }
}

/**
 * Where a page or a drawing shows an icon, a glyph or a picture from:
 *
 * - a `data:` URI is shown as it is;
 * - an image that a `--metamodels` folder has is copied into the site, under `_assets/metamodels/{folder number}/`,
 *   and shown from there, by a path relative to the site's root;
 * - an IRI under a folder's metamodel that no image of the folder stands for is not shown: the metamodel may not be
 *   published, so nothing under it is asked of the network ([withheld]);
 * - any other http(s) IRI is shown at that address, unless meta.linked.archi answers that it has no such file
 *   ([Published.serves]), as la-gram leaves out a badge whose picture does not load;
 * - anything else, such as a relative path or a `file:` URI, is not shown.
 */
class SiteIcons(private val folders: MetamodelFolders = MetamodelFolders.NONE, private val outputDir: File? = null) : IconResolver {
    private companion object {
        /** An icon's text longer than this many characters is not read for drawing. */
        const val MAX_ICON_TEXT = 1_000_000L

        /** The path of an SVG file under meta.linked.archi, in plain characters: `archimate4/icons/glyphs/actor.svg`. */
        val CARRIED_PATH = Regex("[A-Za-z0-9][A-Za-z0-9._/-]*\\.svg")
    }

    private val copied = ConcurrentHashMap<MetamodelFolders.Image, String>()
    private val refused = ConcurrentHashMap.newKeySet<String>()

    override fun href(iconIri: String): String? {
        val value = iconIri.trim()
        if (value.startsWith("data:")) return value
        folders.imageFor(value)?.let { image -> copy(image)?.let { return it } }
        if (folders.claims(value)) {
            refused.add(value)
            return null
        }
        return if ((value.startsWith("https://") || value.startsWith("http://")) && Published.serves(value)) value else null
    }

    /**
     * Returns the addresses [href] has not shown in this run, in order, because they are under a folder's metamodel and
     * no folder has an image for them.
     */
    fun refused(): List<String> = refused.sorted()

    /** Whether an icon that [href] does not show must not be drawn from its own address either, because a folder stands for it. */
    override fun withheld(iconIri: String): Boolean = iconIri.trim().let { folders.claims(it) || folders.imageFor(it) != null }

    /**
     * Returns the text of an icon that is an SVG document, for an element that is drawn as its icon:
     *
     * - the image of a `--metamodels` folder that stands for the icon, when it is an SVG file;
     * - nothing for another icon under a folder's metamodel, which may not be published;
     * - the text of a `data:` URI that holds an SVG document;
     * - for an icon of meta.linked.archi's, the file that the jar carries for la-gram's renderer, so that the two
     *   renderers draw from the same text and the built-in one needs no network for it; else the file as
     *   meta.linked.archi serves it.
     *
     * Returns null for any other icon, and for one that cannot be read. Such an icon is drawn as it is.
     */
    override fun text(iconIri: String): String? {
        val value = iconIri.trim()
        if (value.startsWith("data:")) return svgOfDataUri(value)
        folders.imageFor(value)?.let { image ->
            val file = folders.fileOf(image)?.takeIf { it.extension.equals("svg", ignoreCase = true) && it.length() <= MAX_ICON_TEXT }
            return file?.let { runCatching { it.readText() }.getOrNull() }
        }
        if (folders.claims(value)) return null
        return carried(value) ?: Published.text(value)?.takeIf { it.length <= MAX_ICON_TEXT }
    }

    /** The text of an SVG document in a `data:` URI, in base64 or percent-encoded. Null for any other `data:` URI. */
    private fun svgOfDataUri(uri: String): String? = runCatching {
        val head = uri.substringBefore(',', "").removePrefix("data:")
        if (head.isEmpty() && ',' !in uri || !head.substringBefore(';').equals("image/svg+xml", ignoreCase = true) || uri.length > 2 * MAX_ICON_TEXT) return null
        val data = uri.substringAfter(',')
        if (head.endsWith(";base64", ignoreCase = true)) String(Base64.getDecoder().decode(data.trim()), Charsets.UTF_8)
        // A plus sign in a percent-encoded URI is a plus sign, not a space as in a form.
        else URLDecoder.decode(data.replace("+", "%2B"), Charsets.UTF_8)
    }.getOrNull()

    /**
     * The text of an icon of meta.linked.archi's that the jar carries among the files of la-gram's renderer, which are
     * laid out as meta.linked.archi publishes them. Null for an address that is not a plain path to an SVG file there.
     */
    private fun carried(iri: String): String? {
        if (!iri.startsWith(NS.META)) return null
        val path = iri.removePrefix(NS.META)
        if (!CARRIED_PATH.matches(path) || ".." in path) return null
        return SiteIcons::class.java.getResourceAsStream("/lagram/assets/$path")?.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /**
     * Returns where a drawing by la-gram's renderer shows an image it names at the http(s) [address]: at that address,
     * unless a folder stands for it. Then it is the site's copy, by a path that starts with [back], the way from the
     * page to the site's root; or null, for no image, when the folder has none for the address.
     */
    fun inDrawing(address: String, back: String): String? {
        if (!withheld(address)) return address
        val shown = href(address) ?: return null
        return if (shown.startsWith("${SiteAssets.DIR}/")) back + shown else shown
    }

    /**
     * Copies an image of a `--metamodels` folder into the site, the first time this run asks for it, and returns its
     * path relative to the site's root, with each segment percent-encoded. A copy an earlier run left at that path is
     * replaced: the image may have changed since, and the path may then have stood for another folder's image. Returns
     * null when the run writes no site, or when the folder has no image at that path.
     */
    fun copy(image: MetamodelFolders.Image): String? {
        val site = outputDir ?: return null
        copied[image]?.let { return it }
        val source = folders.fileOf(image) ?: return null
        val path = "${SiteAssets.DIR}/metamodels/${image.folder}/${image.path}"
        val href = path.split('/').joinToString("/") { encodeSegment(it) }
        synchronized(this) {
            copied[image]?.let { return it }
            val target = File(site, path)
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
            copied[image] = href
        }
        return href
    }

    /** Percent-encodes one path segment as UTF-8. A space becomes `%20`, not `+`, because this is a path, not a form. */
    private fun encodeSegment(segment: String): String = URLEncoder.encode(segment, Charsets.UTF_8).replace("+", "%20")
}

/** How a type is shown in the lists, the tree, the legends and the graph, all from its notation. */
data class TypeLook(
    val iri: String,
    val label: String,
    val relationship: Boolean,
    /**
     * The icon beside a name: HTML showing the notation's own pictures, at their published IRIs or, for a metamodel
     * given with `--metamodels`, at their copies in the site by a path relative to the site's root.
     */
    val iconHtml: String,
    /** The glyph the diagram's badge shows (`arch-vis:iconSymbol`), where it is shown from. */
    val glyph: String?,
    /** The picture the notation publishes of the type (`arch:prefVisNotation`): its whole figure. */
    val picture: String?,
    val fill: String?,
    val line: String?,
    /** The core shape it is drawn as — a notation's own shape's fallback. */
    val shape: String?,
    /** How it is drawn: `ShapeWithBadge`, `IconCentric` or `ShapeOnly`. */
    val mode: String,
    val width: Double,
    val height: Double,
    val lineStyle: String?,
    val sourceDecor: String?,
    val targetDecor: String?,
    val group: TypeGroup?,
    val language: String?,
)

/**
 * Each type's look for the lists, the tree and the graph, from the default presentation context's notation. Its icon
 * is the type's picture (`arch:prefVisNotation`, its whole figure); else its glyph (`arch-vis:iconSymbol`) alone; else
 * its shape in its colours, drawn from its notation ([Shapes.elementIconDataUri]). A type without a notation has no
 * icon. A picture or glyph is shown where [icons] says: at its own address for the published notation, or from the
 * site's copy for a metamodel given with `--metamodels`. A relationship without a picture is its whole line, drawn from
 * its notation ([Shapes.relationshipIconDataUri]). A view has the tree's mark for one, ▦.
 */
class TypeLooks(
    private val pack: NotationPack,
    private val styles: NotationStyles,
    private val model: Triples? = null,
    private val icons: IconResolver = SiteIcons(),
) {
    private val looks = ConcurrentHashMap<String, TypeLook>()

    fun look(typeIri: String, relationship: Boolean): TypeLook =
        looks.computeIfAbsent(typeIri + if (relationship) "#rel" else "") { build(typeIri, relationship) }

    fun all(): Collection<TypeLook> = looks.values

    private fun language(typeIri: String): String? =
        if (typeIri.startsWith(NS.META)) typeIri.removePrefix(NS.META).substringBefore('/') else null

    private val VIEW_TYPES = setOf("View", "Diagram", "Catalog", "Matrix")

    /**
     * Returns where an icon is shown from, or null when it cannot be shown. A picture that cannot be shown is passed
     * over for the glyph.
     */
    private fun shown(iri: String?) = iri?.trim()?.takeIf { it.isNotEmpty() }?.let { icons.href(it) }

    private fun build(typeIri: String, relationship: Boolean): TypeLook {
        val label = model?.takeIf { it.hasLabel(typeIri) }?.labelOf(typeIri) ?: pack.typeLabel(typeIri) ?: localName(typeIri)
        val picture = shown(styles.pictureFor(typeIri))
        val title = xml(label)
        if (relationship) {
            val rs = styles.relationshipStyleFor(typeIri)
            val line = rs?.lineColor ?: Defaults.LINE
            // Its picture, else the whole line drawn from its notation — its style, colour and both ends' decorations.
            val icon = if (picture != null) icon(picture, null, null, title) else {
                val drawn = Shapes.relationshipIconDataUri(line, rs?.lineStyle, rs?.sourceDecor, rs?.targetDecor)
                "<span class=\"ti bare line\" title=\"$title\"><img src=\"${xml(drawn)}\" alt=\"\"></span>"
            }
            return TypeLook(typeIri, label, true, icon, null, picture, null, line, null, "ShapeOnly", 0.0, 0.0,
                rs?.lineStyle, rs?.sourceDecor, rs?.targetDecor, pack.groupOf(typeIri), language(typeIri))
        }
        if (typeIri.startsWith(NS.ARCH) && localName(typeIri) in VIEW_TYPES) {
            val mark = when (localName(typeIri)) { "Catalog" -> "☰"; "Matrix" -> "▤"; else -> "▦" }
            return TypeLook(typeIri, label, false, "<span class=\"ti mark\" title=\"$title\">$mark</span>", null, null, null, null, null,
                "ShapeOnly", 120.0, 55.0, null, null, null, pack.groupOf(typeIri), language(typeIri))
        }
        val style = styles.styleFor(typeIri)
        val mode = styles.renderingModeFor(typeIri)
        val glyph = shown(style?.iconSymbol)
        val fill = style?.fillColor ?: Defaults.FILL
        val line = style?.lineColor ?: Defaults.LINE
        val shape = style?.customShape?.fallback ?: style?.shapeType ?: Defaults.SHAPE_TYPE
        return TypeLook(typeIri, label, false, icon(picture, glyph, style, title), glyph, picture, fill, line, shape, mode,
            style?.defaultWidth ?: Defaults.WIDTH, style?.defaultHeight ?: Defaults.HEIGHT, null, null, null, pack.groupOf(typeIri), language(typeIri))
    }

    /**
     * Returns the HTML of a type's icon: the picture, else the glyph alone, else the shape that [style] describes. A
     * type with none of them gets an empty place of the same width, so that the names in a list line up.
     */
    private fun icon(picture: String?, glyph: String?, style: VisualStyle?, title: String): String = when {
        picture != null -> "<span class=\"ti pic\" title=\"$title\"><img src=\"${xml(picture)}\" alt=\"\"></span>"
        glyph != null -> "<span class=\"ti bare\" title=\"$title\"><img src=\"${xml(glyph)}\" alt=\"\"></span>"
        style != null -> "<span class=\"ti bare figure\" title=\"$title\"><img src=\"${xml(Shapes.elementIconDataUri(style))}\" alt=\"\"></span>"
        else -> "<span class=\"ti none\" title=\"$title\"></span>"
    }

    /**
     * Returns a type's icon for a page [back] below the site's root, as the path from that page to the root. An icon
     * copied into the site is linked by a path relative to the root, so [back] goes in front of it. A published icon
     * is linked by its absolute IRI and is left as it is.
     */
    @Suppress("UNUSED_PARAMETER")
    fun iconHtml(look: TypeLook, back: String = "", cls: String = ""): String =
        if (back.isEmpty()) look.iconHtml else look.iconHtml.replace(" src=\"${SiteAssets.DIR}/", " src=\"$back${SiteAssets.DIR}/")
}
