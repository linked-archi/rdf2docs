package archi.linked.rdf2docs.notation

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.slf4j.LoggerFactory
import org.w3c.dom.Node
import org.w3c.dom.ProcessingInstruction
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader
import java.net.IDN
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.LinkOption
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.events.DTD

/**
 * Metamodels given as folders with `--metamodels`, for a model on a metamodel that rdf2docs does not carry: one that is
 * not published, or not published yet. A folder is read the way la-gram reads a folder uploaded through *Upload
 * metamodel or asset files…*, which the kernel's `UploadedAssetSource` reads: every Turtle, TriG and N-Triples document
 * and every image in it and in its subfolders, and each document found by every IRI it can be referred to by (the
 * kernel's KReq 3.6, KReq 3.7, KReq 3.8 and KD-27). The other RDF formats la-gram reads are reported and left out. The
 * same documents and images are given to la-gram's renderer, which reads them with that class, so that the pages and
 * the drawings take the same ones.
 *
 * The folders are numbered from 1 in the order the options give them. Paths are relative to the folder, with `/`
 * between their parts.
 */
class MetamodelFolders private constructor(val folders: List<Folder>) {

    /** A folder given with `--metamodels`: its RDF documents, in path order, and the paths of its images. */
    class Folder internal constructor(val number: Int, val root: File, val documents: List<Document>, val images: Set<String>) {
        /**
         * The IRI bases and the folder paths that stand for each other, judged from each document's IRI and path, the
         * longest IRI base first: how an icon's IRI is matched to an image of the folder ([imageFor]).
         */
        internal val pairs = mutableListOf<Pair<String, String>>()

        /**
         * The bases of the folder's manifests, outside meta.linked.archi, each also with its scheme and host in lower
         * case. Nothing under them is asked of the network: the metamodel is here, and what is not among its files is
         * nowhere (the kernel's KReq 3.7). la-gram claims a manifest's base only when another of the folder's documents
         * is under it (the kernel's KD-27), so it would ask for the missing images of a metamodel kept in one file.
         */
        internal val claimed = mutableListOf<String>()
    }

    /**
     * An RDF document of a folder, and the keys it is found by: the IRIs it says it is (its ontology, version, concept
     * scheme or manifest), the documents those IRIs are in, the IRIs it types and their namespaces. A key is an IRI
     * without its trailing `#` or `/`.
     */
    class Document internal constructor(
        val folder: Int,
        val path: String,
        val statements: Model,
        /** The IRI the kernel's loader knows the document by: its ontology, else its concept scheme, else its manifest's namespace. */
        val documentIri: String?,
        internal val names: Set<String>,
        /** The IRIs it says it is, as written, by their keys: for messages, which name an IRI as the files have it. */
        internal val written: Map<String, String>,
        internal val documents: Set<String>,
        /** The `arch:Metamodel` manifests it holds. */
        val metamodels: List<String>,
    ) {
        internal val typed = HashSet<String>()

        /** The namespaces of what it types, as keys, under the folder's own bases only. */
        internal val namespaces = HashSet<String>()
    }

    /** An image of a folder, by its path in the folder. */
    data class Image(val folder: Int, val path: String)

    /** A folder rdf2docs cannot use. The run stops before it writes anything, with exit code 2. */
    class FolderError(message: String) : Exception(message)

    /**
     * What a model takes from the folders: the manifests of the metamodels it uses ([metamodels]), the documents rdf2docs
     * reads of them ([documents]), and the documents they refer to that no folder has ([elsewhere]), such as the
     * published language an extension imports.
     */
    class Selection(val metamodels: List<String>, val documents: List<Document>, val elsewhere: Set<String>) {
        /** The keys of the IRIs the selected documents say they are. */
        val names: Set<String> = documents.flatMapTo(HashSet()) { it.names }
    }

    /**
     * The IRIs that the folders' documents say they are, and the namespaces that they declare things in, as keys in
     * alphabetical order ([describes]). IRIs under meta.linked.archi are left out, because they are published there.
     */
    val described: Set<String> = folders.flatMap { it.documents }.flatMap { it.names + it.namespaces }
        .filterNot { it.startsWith(NS.META) }.toSortedSet()

    /**
     * Whether [iri] is a name of a folder's metamodel: a document of the folder, or anything in a namespace that one of
     * its documents declares things in, such as a type, a property, a viewpoint or a manifest. It does not matter
     * whether a page is made from that document. Such an IRI may not be published, so a site shows it without a link.
     */
    fun describes(iri: String): Boolean = key(iri) in described || key(namespaceOf(iri)) in described

    /**
     * Returns the document [iri] stands for: the document that says it is that IRI, then the one whose names are in
     * that document, then the one that types the IRI, then the one that types something in its namespace. A later
     * folder is asked before an earlier one at each step, as a later upload is in la-gram. Returns null when no folder
     * has one.
     */
    fun find(iri: String): Document? {
        val key = key(iri)
        val newestFirst = folders.asReversed()
        for (level in 0..3) {
            for (folder in newestFirst) {
                folder.documents.firstOrNull { doc ->
                    when (level) {
                        0 -> key in doc.names
                        1 -> key in doc.documents
                        2 -> key in doc.typed
                        else -> key in doc.namespaces
                    }
                }?.let { return it }
            }
        }
        return null
    }

    /**
     * Returns the image an icon's IRI stands for, as the kernel's `resourcePathFor` finds it: the image at the matching
     * path under a folder whose documents' IRIs share the icon's base; failing that, the one image of the folders with
     * the icon's file name. The IRI is matched as written and as a browser would ask for it ([spellings]). Returns null
     * when there is none, or when several images have that name.
     */
    fun imageFor(iri: String): Image? {
        if (folders.isEmpty()) return null
        val cleans = spellings(iri).map { it.replace(Regex("[?#].*$"), "") }
        for (clean in cleans) {
            for (folder in folders.asReversed()) {
                for ((base, dir) in folder.pairs) {
                    if (!clean.startsWith(base)) continue
                    val candidate = dir + clean.substring(base.length)
                    if (candidate in folder.images) return Image(folder.number, candidate)
                }
            }
        }
        val name = cleans.first().substringAfterLast('/')
        if (name.isEmpty()) return null
        return folders.flatMap { folder -> folder.images.filter { it == name || it.endsWith("/$name") }.map { Image(folder.number, it) } }
            .singleOrNull()
    }

    /**
     * Whether [iri] is under a folder's manifest's base, as written or as a browser would ask for it ([spellings]), and
     * so not to be asked of the network.
     */
    fun claims(iri: String): Boolean =
        spellings(iri).any { spelling -> folders.any { folder -> folder.claimed.any { spelling.startsWith(it) } } }

    /** The file of an image of a folder, or null when the folder has no image at that path. */
    fun fileOf(image: Image): File? {
        val folder = folders.firstOrNull { it.number == image.folder } ?: return null
        return if (image.path in folder.images) fileIn(folder, image.path) else null
    }

    /**
     * Chooses the metamodels a model uses from the folders: each one it declares (`arch:modelConformsToMetamodel`, given
     * as [declared]), and each one whose own documents, the manifest's and those its parts name, type something in the
     * namespace of a type the model uses ([modelIris], less the declared metamodels). A metamodel that only imports one
     * the model uses, such as an extension of it, is not chosen. Of each one chosen, the documents rdf2docs reads: its
     * manifest, its ontology, taxonomy, notation set and presentation contexts, the notation sets those contexts use,
     * and what each of them imports, where a folder has it.
     */
    fun select(modelIris: Set<String>, declared: Collection<String>): Selection {
        if (folders.isEmpty()) return Selection(emptyList(), emptyList(), emptySet())
        // A declared metamodel is chosen by its IRI, not by its namespace, so that another manifest in that namespace is
        // not chosen with it.
        val namespaces = (modelIris - declared.toSet()).mapTo(HashSet()) { key(namespaceOf(it)) }
        val metamodels = mutableListOf<String>()
        val documents = linkedSetOf<Document>()
        val elsewhere = linkedSetOf<String>()
        for (folder in folders) for (home in folder.documents) for (manifest in home.metamodels) {
            if (manifest in metamodels) continue
            val wanted = manifest in declared || declared.any { '#' !in it.trimEnd('#') && find(it) == home } ||
                ownDocuments(manifest, home).first.any { doc -> doc.namespaces.any { it in namespaces } }
            if (!wanted) continue
            val (parts, outside) = documentsOf(manifest, home)
            metamodels.add(manifest)
            documents.addAll(parts)
            elsewhere.addAll(outside)
        }
        return Selection(metamodels, documents.toList(), elsewhere)
    }

    /** Whether a folder holds the metamodel [iri] names: a manifest by that IRI, or the document that holds one. */
    fun holds(iri: String): Boolean =
        folders.any { folder -> folder.documents.any { iri in it.metamodels } } || find(iri)?.metamodels?.isNotEmpty() == true

    /**
     * The metamodel [manifest]'s own documents: the one its manifest is in ([home]) and those its parts name ([PARTS]),
     * where a folder has them. Also returns the IRIs of the parts no folder has.
     */
    private fun ownDocuments(manifest: String, home: Document): Pair<LinkedHashSet<Document>, LinkedHashSet<String>> {
        val found = linkedSetOf(home)
        val outside = linkedSetOf<String>()
        val subject = iri(manifest)
        for (part in PARTS) {
            for (statement in home.statements.filter(subject, iri(NS.ARCH + part), null)) {
                val document = documentIriFor((statement.`object` as? IRI)?.stringValue() ?: continue)
                find(document)?.let { found.add(it) } ?: outside.add(document)
            }
        }
        return found to outside
    }

    /**
     * The documents of the metamodel [manifest] that rdf2docs reads, found in the folders, and the IRIs of the ones no
     * folder has. Follows the manifest's parts, then every `owl:imports` and every `arch:usesNotationSet` of what it
     * found, as the kernel's loader does.
     */
    private fun documentsOf(manifest: String, home: Document): Pair<List<Document>, Set<String>> {
        val (found, outside) = ownDocuments(manifest, home)
        val queue = ArrayDeque(found)
        while (queue.isNotEmpty()) {
            val doc = queue.removeFirst()
            for (predicate in FOLLOWED) {
                for (statement in doc.statements.filter(null, iri(predicate), null)) {
                    val document = documentIriFor((statement.`object` as? IRI)?.stringValue() ?: continue)
                    val next = find(document)
                    if (next == null) outside.add(document) else if (found.add(next)) queue.add(next)
                }
            }
        }
        return found.toList() to outside
    }

    companion object {
        private val log = LoggerFactory.getLogger(MetamodelFolders::class.java)

        /** No folders: a run without `--metamodels`. */
        val NONE = MetamodelFolders(emptyList())

        private const val OWL = "http://www.w3.org/2002/07/owl#"

        /**
         * The parts of a manifest that rdf2docs reads: the ontology for the types' names and parents, the taxonomy for
         * their groups, the notation set and the presentation contexts. The kernel's loader follows more of them
         * (shapes, viewpoints, reference data), which no page reads.
         */
        private val PARTS = listOf("modelConcepts", "conceptClassification", "notationSet", "presentationContextScheme")

        /** What leads from a document to another: its imports, and the notation sets its presentation contexts use. */
        private val FOLLOWED = listOf(OWL + "imports", NS.ARCH + "usesNotationSet")

        /** The images a folder may hold, by extension, as la-gram's upload takes them. */
        private val IMAGE_EXTENSIONS = listOf(".svg", ".png", ".jpg", ".jpeg", ".gif", ".webp")

        /**
         * The RDF formats rdf2docs reads, by a file's last extension, case aside, as la-gram's upload tells a file's
         * format: `onto.ttl.bak` or `onto.ttl.gz` is not read.
         */
        private val RDF_EXTENSIONS = mapOf("ttl" to RDFFormat.TURTLE, "trig" to RDFFormat.TRIG, "nt" to RDFFormat.NTRIPLES)

        /** RDF formats la-gram's upload reads and rdf2docs has no parser for: such a file is reported and left out. */
        private val UNREAD_RDF_EXTENSIONS = listOf(".jsonld", ".rdf", ".owl", ".nq")

        /** Elements of an SVG, case aside, that run a script or load a document of their own when the SVG is opened by itself. */
        private val ACTIVE_ELEMENTS = setOf("script", "iframe", "frame", "frameset", "embed", "object", "applet", "handler", "listener")

        /**
         * Reads the folders, every document of each parsed. Throws [FolderError] when a path is not a folder, when a
         * folder is given twice or inside another folder given, when a document cannot be parsed, or when documents of
         * two folders say they are the same IRI, since which one stands for it would then depend on the order of the
         * options.
         */
        fun read(roots: List<File>): MetamodelFolders {
            if (roots.isEmpty()) return NONE
            val seen = LinkedHashMap<File, File>()
            for (root in roots) {
                val same = seen.putIfAbsent(root.canonicalFile, root) ?: continue
                throw FolderError("--metamodels ${root.path}: this folder is given twice" +
                    (if (same.path != root.path) ", also as ${same.path}" else "") + ". Give each folder once.")
            }
            // A folder inside another one given would be read twice, its documents saying they are what they say twice.
            // A path that is not a folder is left to readFolder, which says what is wrong with it.
            val given = seen.filterKeys { it.isDirectory }
            for ((inner, path) in given) for ((outer, other) in given) {
                if (inner != outer && inner.toPath().startsWith(outer.toPath())) {
                    throw FolderError("--metamodels ${path.path}: this folder is inside ${other.path}, which is given too. " +
                        "Give only one of them.")
                }
            }
            val folders = roots.mapIndexed { index, root -> readFolder(index + 1, root) }
            val owners = HashMap<String, Pair<String, Document>>()
            for (folder in folders) {
                for (doc in folder.documents) for ((key, iri) in doc.written) {
                    val first = owners.putIfAbsent(key, iri to doc) ?: continue
                    val other = first.second
                    if (other.folder == doc.folder) {
                        log.warn("--metamodels {}: {} and {} both say they are <{}>; {} is read for it, as it comes first by path",
                            folder.root.path, other.path, doc.path, iri, other.path)
                        continue
                    }
                    throw FolderError("--metamodels: both ${File(folders[other.folder - 1].root, other.path).path} and " +
                        "${File(folder.root, doc.path).path} say they are <$iri>. Give only one of the two folders that hold them.")
                }
            }
            for (folder in folders) {
                val manifests = folder.documents.sumOf { it.metamodels.size }
                log.info("--metamodels folder {} ({}): documents: {}, images: {}, metamodels: {}",
                    folder.number, folder.root.path, folder.documents.size, folder.images.size, manifests)
            }
            return MetamodelFolders(folders)
        }

        private fun readFolder(number: Int, root: File): Folder {
            if (!root.exists()) throw FolderError("--metamodels ${root.path}: there is no such folder")
            if (!root.isDirectory) throw FolderError("--metamodels ${root.path}: this is a file, not a folder")
            // A hidden file or folder is left out, as la-gram's upload leaves it out. So is a symbolic link in the folder,
            // which could bring a file from elsewhere on the disk into the site.
            val hidden = mutableListOf<File>()
            val links = mutableListOf<File>()
            fun isHidden(file: File) = (file != root && file.name.startsWith(".")).also { if (it) hidden.add(file) }
            fun linked(file: File) = (file != root && Files.isSymbolicLink(file.toPath())).also { if (it) links.add(file) }
            val files = root.walkTopDown().onEnter { !isHidden(it) && !linked(it) }
                .filter { !isHidden(it) && !linked(it) && it.isFile }
                .map { it.relativeTo(root).invariantSeparatorsPath to it }
                .sortedBy { it.first }
                .toList()
            for (path in hidden.filter(::hasDocumentOrImage).map { it.relativeTo(root).invariantSeparatorsPath }.sorted()) {
                log.warn("--metamodels {}: {} is hidden, and is left out", root.path, path)
            }
            for (link in links.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()) {
                log.warn("--metamodels {}: {} is a symbolic link, and is left out", root.path, link)
            }
            val documents = mutableListOf<Document>()
            val images = linkedSetOf<String>()
            for ((path, file) in files) {
                val lower = path.lowercase()
                if (IMAGE_EXTENSIONS.any { lower.endsWith(it) }) {
                    val active = if (lower.endsWith(".svg")) activeContent(file) else null
                    if (active == null) images.add(path)
                    else log.warn(
                        "--metamodels {}: {} is left out: {}. An SVG copied into a site must not be able to run a script when it is opened by itself.",
                        root.path, path, active,
                    )
                    continue
                }
                val format = RDF_EXTENSIONS[file.name.lowercase().substringAfterLast('.', "")]
                if (format == null) {
                    if (UNREAD_RDF_EXTENSIONS.any { lower.endsWith(it) }) {
                        log.warn("--metamodels {}: {} is left out. rdf2docs reads Turtle, TriG and N-Triples, not this format.", root.path, path)
                    }
                    continue
                }
                val base = file.toURI().toString()
                val statements = try {
                    file.inputStream().use { Rio.parse(it, base, format) }
                } catch (e: Exception) {
                    throw FolderError("--metamodels: ${file.path} cannot be read as ${format.name}: ${e.message}")
                }
                index(number, path, statements, base)?.let { documents.add(it) }
                    ?: log.info("--metamodels {}: {} is left out: it describes a model, not a metamodel", root.path, path)
            }
            val folder = Folder(number, root, documents, images)
            finishIndex(folder)
            return folder
        }

        /**
         * Whether a hidden file is an RDF document or an image, or a hidden folder has one, so that the run says that it
         * is left out. Other hidden files and folders, such as `.DS_Store` and `.git`, are usual in a folder and would
         * not be read anyway. Symbolic links in the folder are not followed.
         */
        private fun hasDocumentOrImage(hidden: File): Boolean =
            hidden.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }.any { isDocumentOrImage(it.name) && it.isFile }

        private fun isDocumentOrImage(fileName: String): Boolean {
            val lower = fileName.lowercase()
            // On a disk that cannot keep a file's macOS metadata, macOS puts the metadata of onto.ttl in a file ._onto.ttl.
            if (lower.startsWith("._")) return false
            return lower.substringAfterLast('.', "") in RDF_EXTENSIONS || (IMAGE_EXTENSIONS + UNREAD_RDF_EXTENSIONS).any { lower.endsWith(it) }
        }

        /**
         * Indexes one document by the IRIs it says it is. Returns null for a file that describes a model (an
         * `arch:Model`) and no metamodel: a model kept beside its metamodel is not one of its documents.
         */
        private fun index(folder: Int, path: String, statements: Model, base: String): Document? {
            val ontologies = mutableListOf<String>()
            val schemes = mutableListOf<String>()
            val metamodels = mutableListOf<String>()
            val versions = mutableListOf<String>()
            val typed = mutableListOf<String>()
            var model = false
            for (statement in statements) {
                val subject = (statement.subject as? IRI)?.stringValue() ?: continue
                val predicate = statement.predicate.stringValue()
                if (predicate == OWL + "versionIRI" && statement.`object` is IRI) versions.add(statement.`object`.stringValue())
                if (predicate != NS.TYPE) continue
                typed.add(subject)
                when (statement.`object`.stringValue()) {
                    OWL + "Ontology" -> ontologies.add(subject)
                    NS.SKOS + "ConceptScheme" -> schemes.add(subject)
                    NS.ARCH + "Metamodel" -> metamodels.add(subject)
                    NS.ARCH + "Model" -> model = true
                }
            }
            if (model && metamodels.isEmpty()) return null
            // An IRI made from the file's own address, for a document written with relative IRIs and no @base, names
            // nothing a model or a manifest can refer to.
            fun named(iri: String) = !iri.startsWith(base) && !iri.startsWith("file:")
            val names = (ontologies + versions + schemes + metamodels).filter(::named).distinct()
            val documentIri = ontologies.firstOrNull(::named) ?: schemes.firstOrNull(::named)
                ?: metamodels.firstOrNull(::named)?.let(::namespaceOf) ?: mostCommonNamespace(typed.filter(::named))
            val doc = Document(
                folder, path, statements, documentIri,
                names.mapTo(HashSet(), ::key),
                LinkedHashMap<String, String>().apply { for (name in names) putIfAbsent(key(name), name) },
                names.mapNotNull(::documentOf).mapTo(HashSet(), ::key),
                metamodels.filter(::named).distinct(),
            )
            doc.typed.addAll(typed.filter(::named))
            return doc
        }

        /**
         * Completes a folder's index once all its documents are read: what each document types is kept only under the
         * bases of the IRIs the folder's documents say they are, and never under meta.linked.archi, so that a document
         * that also declares `skos:prefLabel` does not stand for SKOS (the kernel's KD-27). Then the manifests' claimed
         * bases and the pairs of IRI bases and folder paths.
         */
        private fun finishIndex(folder: Folder) {
            val bases = folder.documents.flatMap { doc -> doc.names + listOfNotNull(doc.documentIri?.let(::key)) }
                .map(::baseOf).filter { it.isNotEmpty() && !it.startsWith(NS.META) }.toSet()
            for (doc in folder.documents) {
                val typed = doc.typed.toList()
                doc.typed.clear()
                for (iri in typed) {
                    if (iri.startsWith(NS.META) || bases.none { iri.startsWith(it) }) continue
                    doc.typed.add(key(iri))
                    doc.namespaces.add(key(namespaceOf(iri)))
                }
            }
            for (doc in folder.documents) for (manifest in doc.metamodels) {
                val base = baseOf(manifest)
                if (base.isEmpty() || base.startsWith(NS.META)) continue
                for (spelling in spellings(base)) if (spelling !in folder.claimed) folder.claimed.add(spelling)
            }
            for (doc in folder.documents) {
                val pair = doc.documentIri?.let { basePair(it, doc.path) } ?: continue
                if (pair !in folder.pairs) folder.pairs.add(pair)
            }
            // Longest base first; a stable sort keeps documents with bases of one length in path order.
            folder.pairs.sortByDescending { it.first.length }
        }

        /**
         * Returns the keys of the IRIs a document says it is: its ontologies, their versions, its concept schemes and its
         * manifests. A packed file whose keys a folder's document has is left out of the pack: the folder's copy is read
         * in its place, as la-gram asks its upload before its own copy.
         */
        fun namesOf(statements: Model): Set<String> {
            val names = HashSet<String>()
            for (statement in statements) {
                val subject = (statement.subject as? IRI)?.stringValue() ?: continue
                val predicate = statement.predicate.stringValue()
                if (predicate == OWL + "versionIRI" && statement.`object` is IRI) names.add(key(statement.`object`.stringValue()))
                if (predicate == NS.TYPE && statement.`object`.stringValue() in DOCUMENT_TYPES) names.add(key(subject))
            }
            return names
        }

        private val DOCUMENT_TYPES = setOf(OWL + "Ontology", NS.SKOS + "ConceptScheme", NS.ARCH + "Metamodel")

        /**
         * Returns the file at [path] in [folder], or null when it is not a plain file inside the folder: missing, a
         * folder, a symbolic link, or under one. The folder may have changed since it was read.
         */
        internal fun fileIn(folder: Folder, path: String): File? {
            val file = File(folder.root, path)
            if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
            return file.takeIf { it.canonicalFile.startsWith(folder.root.canonicalFile) }
        }

        /**
         * Says why an SVG file could run a script when a browser opens it by itself, at the address a site serves it
         * from, or returns null when it cannot. Such a file has a script, a frame or an embedded document in it, an event
         * handler attribute, a `javascript:` link, or a style sheet that transforms it, named before its root element or
         * inside its DOCTYPE; or it has XSLT in it, or it is not well-formed XML, or it is too large or too deep for the
         * XML parser's limits. Pictures in a page, `<img>` and SVG `<image>`, never run scripts: only an SVG opened by
         * itself does.
         */
        internal fun activeContent(file: File): String? {
            val parser = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isXIncludeAware = false
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                // A DOCTYPE, which drawing programs write, is allowed; its DTD and any external entity are never read.
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> InputSource(StringReader("")) }
                setErrorHandler(object : ErrorHandler {
                    override fun warning(e: SAXParseException) {}
                    override fun error(e: SAXParseException) {}
                    override fun fatalError(e: SAXParseException) = throw e
                })
            }
            val document = try {
                parser.parse(file)
            } catch (e: Exception) {
                // A limit of the JDK's XML parser, such as the depth of elements its jaxp.properties allows, says which.
                val limit = e.message?.let { Regex("JAXP0001\\d+:[^\\n]*").find(it)?.value?.trim()?.trimEnd('.') }
                return if (limit != null) "it is beyond a limit of the XML parser ($limit)" else "it is not well-formed XML"
            }
            // A processing instruction inside the DOCTYPE, which WebKit applies as a style sheet, has no node in the
            // document: it is in the DOCTYPE's text, as written.
            val doctype = try { doctypeOf(file) } catch (e: Exception) { return "it is not well-formed XML" }
            if (doctype?.contains("<?") == true) return "it names a style sheet to apply to it"
            fun check(node: Node): String? {
                when (node.nodeType) {
                    Node.PROCESSING_INSTRUCTION_NODE ->
                        if ((node as ProcessingInstruction).target.equals("xml-stylesheet", true)) return "it names a style sheet to apply to it"
                    Node.ELEMENT_NODE -> {
                        val name = node.localName ?: node.nodeName
                        if (name.lowercase() in ACTIVE_ELEMENTS) return "it has a <$name> element"
                        if (node.namespaceURI == XSLT) return "it has XSLT in it"
                        val attributes = node.attributes
                        for (i in 0 until attributes.length) {
                            val attribute = attributes.item(i)
                            val local = (attribute.localName ?: attribute.nodeName).lowercase()
                            if (local.startsWith("on") || local == "srcdoc") return "it has an ${attribute.nodeName} attribute"
                            // An animation can set an event handler attribute too.
                            if (local == "attributename" && attribute.nodeValue.trim().lowercase().startsWith("on")) {
                                return "it animates an event handler attribute"
                            }
                            val value = attribute.nodeValue.filterNot { it.isWhitespace() || it < ' ' }.lowercase()
                            if ("javascript:" in value || "vbscript:" in value) return "it has a script link in its ${attribute.nodeName} attribute"
                        }
                    }
                }
                var child = node.firstChild
                while (child != null) {
                    check(child)?.let { return it }
                    child = child.nextSibling
                }
                return null
            }
            return check(document)
        }

        private const val XSLT = "http://www.w3.org/1999/XSL/Transform"

        /**
         * Returns an SVG file's DOCTYPE as written, its internal subset included, or null when it has none. Its DTD and
         * any external entity are never read.
         */
        private fun doctypeOf(file: File): String? = file.inputStream().use { input ->
            val events = XMLInputFactory.newInstance().apply {
                setProperty(XMLInputFactory.SUPPORT_DTD, true)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
                setXMLResolver { _, _, _, _ -> ByteArrayInputStream(ByteArray(0)) }
            }.createXMLEventReader(input)
            try {
                while (events.hasNext()) {
                    val event = events.nextEvent()
                    if (event is DTD) return@use event.documentTypeDeclaration
                    if (event.isStartElement) return@use null
                }
                null
            } finally {
                events.close()
            }
        }

        /**
         * Returns [iri], the address a browser asks for when it is given [iri] ([asBrowserReads]), and that address with
         * each run of slashes in its path written as one ([withSlashesFolded]), so that an address under a folder's
         * metamodel is matched however it is spelled. An address that starts with `//` is read with `http:` and with
         * `https:`, since it takes the scheme of the page it is on. An IRI that is not an http(s) address, or that the
         * reading cannot take, is returned alone: this never throws.
         */
        internal fun spellings(iri: String): List<String> {
            val found = linkedSetOf(iri)
            // A browser drops tabs and line breaks anywhere in an address, and spaces and controls at either end.
            val cleaned = iri.filterNot { it == '\t' || it == '\n' || it == '\r' }.trim { it <= ' ' }
            val schemeless = cleaned.length >= 2 && cleaned[0] in "/\\" && cleaned[1] in "/\\"
            for (scheme in if (schemeless) listOf("http:", "https:") else listOf("")) {
                val read = try { asBrowserReads(scheme + cleaned) } catch (e: Exception) { null } ?: continue
                found.add(read)
                found.add(withSlashesFolded(read))
            }
            return found.toList()
        }

        /**
         * Returns [address], as [asBrowserReads] returns it, with each run of slashes in its path written as one slash.
         * nginx and Apache read `/a//b` as `/a/b` by default, so both ask a server for the same file.
         */
        private fun withSlashesFolded(address: String): String {
            val pathAt = address.indexOf('/', address.indexOf("://") + 3)
            if (pathAt == -1) return address
            val queryAt = address.indexOfAny(charArrayOf('?', '#'), pathAt).let { if (it == -1) address.length else it }
            return address.substring(0, pathAt) + address.substring(pathAt, queryAt).replace(SLASHES, "/") + address.substring(queryAt)
        }

        /**
         * Returns the address a browser asks for when it is given the http(s) [address], as the WHATWG URL standard
         * reads it, in the form a server reads alike however it was written; null when [address] is not an http(s)
         * address. In that form:
         * - the scheme and the host are in lower case, the host percent-decoded, in its ASCII form, without a trailing
         *   dot, and an IPv4 address written as a number ([ipv4]) in its dotted form;
         * - a user name and password, and the scheme's default port, are left out;
         * - backslashes before the query are slashes, as is any number of them after the scheme;
         * - the path has its percent-encoded letters, digits and `-._~` decoded, its other percent-encodings in upper
         *   case, the characters a browser encodes encoded, and its `.` and `..` segments resolved.
         *
         * [address] must have no tabs or line breaks ([spellings] removes them).
         */
        private fun asBrowserReads(address: String): String? {
            val colon = address.indexOf(':')
            if (colon <= 0) return null
            val scheme = address.substring(0, colon).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = address.substring(colon + 1).trimStart('/', '\\')
            val authorityEnd = rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }.let { if (it == -1) rest.length else it }
            val authority = rest.substring(0, authorityEnd).substringAfterLast('@')
            val portAt = if (authority.endsWith(']')) -1 else authority.lastIndexOf(':')
            val host = hostAsRead(if (portAt == -1) authority else authority.substring(0, portAt)) ?: return null
            val portText = if (portAt == -1) "" else authority.substring(portAt + 1)
            if (!portText.all { it in '0'..'9' }) return null
            val port = if (portText.isEmpty()) null else portText.toIntOrNull()?.takeIf { it <= 65535 } ?: return null
            val shownPort = if (port == null || port == (if (scheme == "http") 80 else 443)) "" else ":$port"
            val tail = rest.substring(authorityEnd)
            val queryAt = tail.indexOfFirst { it == '?' || it == '#' }.let { if (it == -1) tail.length else it }
            return "$scheme://$host$shownPort${pathAsRead(tail.substring(0, queryAt).replace('\\', '/'))}${tail.substring(queryAt)}"
        }

        /** Returns a URL's host as a browser reads it ([asBrowserReads]), or null when there is none. */
        private fun hostAsRead(written: String): String? {
            val decoded = percentDecode(written).removeSuffix(".")
            if (decoded.isEmpty()) return null
            if (decoded.startsWith("[")) return decoded.lowercase()
            // IDN.toASCII throws an IllegalArgumentException for a name it cannot convert, and a plain RuntimeException
            // for a label longer than 1000 UTF-16 units once it is mapped, which 56 copies of U+FDFA already are. It
            // turns an ideographic or full-width full stop into a dot, so the host can end with a dot only now.
            val ascii = try { IDN.toASCII(decoded, IDN.ALLOW_UNASSIGNED) } catch (e: Exception) { decoded }
            val host = ascii.removeSuffix(".").lowercase()
            if (host.isEmpty()) return null
            return ipv4(host) ?: host
        }

        /**
         * Returns an IPv4 address written as a browser also reads one, in up to four parts, each a decimal, an octal
         * (`0…`) or a hexadecimal (`0x…`) number, in its dotted form: `127.0.0.1` for `0x7f.1` or `2130706433`. Returns
         * null for a host whose last part is not a number, which is a name, and for one a browser does not read.
         */
        private fun ipv4(host: String): String? {
            val parts = host.split('.')
            // A part may have any number of leading zeros. One too long for any part is read as Long.MAX_VALUE, so that
            // the checks below refuse it.
            fun number(part: String): Long? {
                val (digits, radix) = when {
                    part.startsWith("0x") -> part.substring(2) to 16
                    part.length > 1 && part.startsWith("0") -> part.substring(1) to 8
                    else -> part to 10
                }
                if (digits.isEmpty()) return if (radix == 16) 0L else null
                if (!digits.all { it in '0'..'9' && it - '0' < radix || radix == 16 && it in 'a'..'f' }) return null
                val significant = digits.trimStart('0')
                return when {
                    significant.isEmpty() -> 0L
                    significant.length > 11 -> Long.MAX_VALUE
                    else -> significant.toLong(radix)
                }
            }
            number(parts.last()) ?: return null
            if (parts.size > 4) return null
            val numbers = parts.map { number(it) ?: return null }
            if (numbers.dropLast(1).any { it > 255 } || numbers.last() >= 1L shl (8 * (5 - numbers.size))) return null
            var value = numbers.last()
            for ((index, n) in numbers.dropLast(1).withIndex()) value += n shl (8 * (3 - index))
            return (3 downTo 0).joinToString(".") { ((value shr (8 * it)) and 0xFF).toString() }
        }

        /** Returns a URL's path as a browser asks for it, and as a server reads it ([asBrowserReads]). */
        private fun pathAsRead(written: String): String {
            val decoded = UNRESERVED_ESCAPE.replace(written) { it.value.substring(1).toInt(16).toChar().toString() }
                .replace(PERCENT_ESCAPE) { it.value.uppercase() }
            val parts = (if (decoded.startsWith("/")) decoded else "/$decoded").split('/')
            val segments = mutableListOf<String>()
            for ((index, part) in parts.withIndex()) {
                if (index == 0) continue
                val last = index == parts.lastIndex
                when (part) {
                    "." -> if (last) segments.add("")
                    ".." -> { segments.removeLastOrNull(); if (last) segments.add("") }
                    else -> segments.add(part)
                }
            }
            return "/" + segments.joinToString("/") { encodeForPath(it) }
        }

        /** Returns [segment] with the characters a browser percent-encodes in a path encoded, as UTF-8. */
        private fun encodeForPath(segment: String): String {
            if (segment.all { it in '!'..'~' && it !in PATH_ENCODED }) return segment
            return buildString {
                for (byte in segment.toByteArray(Charsets.UTF_8)) {
                    val c = byte.toInt() and 0xFF
                    if (c in 0x21..0x7E && c.toChar() !in PATH_ENCODED) append(c.toChar()) else append("%%%02X".format(c))
                }
            }
        }

        /** Returns [text] percent-decoded as UTF-8, or as it is when it has an escape that is not one. */
        private fun percentDecode(text: String): String =
            if ('%' !in text) text else try { URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8) } catch (e: IllegalArgumentException) { text }

        /** A percent-encoded letter, digit, `-`, `.`, `_` or `~`, which a server reads as the character itself. */
        private val UNRESERVED_ESCAPE = Regex("%(?:3[0-9]|4[1-9A-F]|5[0-9AF]|6[1-9A-F]|7[0-9AE]|2[DE])", RegexOption.IGNORE_CASE)
        private val PERCENT_ESCAPE = Regex("%[0-9a-fA-F]{2}")
        private val SLASHES = Regex("/{2,}")
        /** Printable ASCII characters a browser percent-encodes in a path, beside spaces, controls and the rest of Unicode. */
        private const val PATH_ENCODED = "\"#<>?`{}"

        /** An IRI as the index keys it: without its trailing `#` or `/`. */
        fun key(iri: String): String = iri.trimEnd('#', '/')

        /** The IRI up to and including its last `#` or `/`: the namespace it is in. */
        fun namespaceOf(iri: String): String {
            val at = maxOf(iri.lastIndexOf('#'), iri.lastIndexOf('/'))
            return if (at == -1) iri else iri.substring(0, at + 1)
        }

        /**
         * The document the kernel's loader asks for when a manifest names an individual: the IRI up to and including its
         * `#`. `…/presentation-contexts#` for `…/presentation-contexts#CloudContexts`. An IRI without a `#` is itself.
         */
        fun documentIriFor(iri: String): String {
            val hash = iri.indexOf('#')
            return if (hash == -1) iri else iri.substring(0, hash + 1)
        }

        /** The document an individual's IRI is in, up to and including its `#`; null for an IRI that is a document itself. */
        private fun documentOf(iri: String): String? {
            val hash = iri.indexOf('#')
            return if (hash == -1 || hash == iri.length - 1) null else iri.substring(0, hash + 1)
        }

        /** The IRI without its fragment, up to and including its last `/`: where its document sits. */
        internal fun baseOf(iri: String): String {
            val document = iri.substringBefore('#')
            val authority = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/]*").find(document)?.value
            if (authority != null) {
                val slash = document.lastIndexOf('/')
                return if (slash < authority.length) "$authority/" else document.substring(0, slash + 1)
            }
            return document.substring(0, document.lastIndexOf(':') + 1)
        }

        /**
         * The IRI base and the folder path that stand for each other, judged from one document: the IRI's path segments
         * (its fragment and trailing `/` dropped) and the file's (its extension dropped) are matched from the end, and
         * what is left of each is the pair. When nothing matches, the IRI's last segment and the file's name are taken to
         * correspond (the kernel's KD-27).
         */
        internal fun basePair(iri: String, path: String): Pair<String, String>? {
            val url = iri.substringBefore('#').trimEnd('/')
            val withPath = if (url.indexOf('/', url.indexOf("//") + 2) >= 0) url else "$url/"
            val match = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://[^/]+/)(.*)$").find(withPath) ?: return null
            val iriSegments = match.groupValues[2].takeIf { it.isNotEmpty() }?.split('/') ?: emptyList()
            val fileSegments = path.split('/').toMutableList()
            fileSegments[fileSegments.size - 1] = fileSegments.last().replace(Regex("\\.[^.]*$"), "")
            var common = 0
            while (common < iriSegments.size && common < fileSegments.size &&
                iriSegments[iriSegments.size - 1 - common] == fileSegments[fileSegments.size - 1 - common]
            ) common++
            if (common == 0 && iriSegments.isNotEmpty()) common = 1
            fun join(segments: List<String>) = segments.joinToString("") { "$it/" }
            return match.groupValues[1] + join(iriSegments.dropLast(common)) to join(fileSegments.dropLast(common))
        }

        /** The namespace most of these IRIs are in; null for none. */
        private fun mostCommonNamespace(iris: List<String>): String? =
            iris.groupingBy(::namespaceOf).eachCount().entries.fold(null as Map.Entry<String, Int>?) { best, e ->
                if (best == null || e.value > best.value) e else best
            }?.key
    }
}
