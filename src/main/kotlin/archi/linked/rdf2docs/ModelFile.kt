package archi.linked.rdf2docs

import org.eclipse.rdf4j.common.io.ZipUtil
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.eclipse.rdf4j.rio.helpers.RioCompression
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/** The model file given with `--input`. It may be compressed with gzip, zstd or zlib. */
internal class ModelFile(private val file: File) {

    /**
     * The RDF format, told from the file's name. The extension of a compressed file is passed over, so `model.trig.gz`
     * is TriG. The format is Turtle when the name says nothing about it.
     */
    val format: RDFFormat = Rio.getParserFormatForFileName(file.name).orElse(RDFFormat.TURTLE)

    /** Checks whether the file is a ZIP archive, from its first bytes and not from its name. */
    fun isZip(): Boolean = Files.newInputStream(file.toPath()).buffered().use { ZipUtil.isZipStream(it) }

    /** Opens the model's text. A compressed file is recognised by its first bytes and decompressed as it is read. */
    fun open(): InputStream = RioCompression.decompressIfDetected(Files.newInputStream(file.toPath()))
}
