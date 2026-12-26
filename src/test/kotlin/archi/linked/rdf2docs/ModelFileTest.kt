package archi.linked.rdf2docs

import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.helpers.RioCompression
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The format and the text of the model file, compressed or not. */
class ModelFileTest {

    @TempDir
    lateinit var folder: File

    @Test
    fun `the format is told from the file's name, whether the file is compressed or not`() {
        mapOf(
            "shop.ttl" to RDFFormat.TURTLE,
            "shop.trig" to RDFFormat.TRIG,
            "shop.nt" to RDFFormat.NTRIPLES,
            "shop.ttl.gz" to RDFFormat.TURTLE,
            "shop.trig.gz" to RDFFormat.TRIG,
            "shop.trig.zst" to RDFFormat.TRIG,
            "shop.v2.trig" to RDFFormat.TRIG,
            "shop" to RDFFormat.TURTLE,
        ).forEach { (name, format) -> assertEquals(format, ModelFile(File(folder, name)).format, name) }
    }

    @Test
    fun `a model compressed with gzip, zstd or zlib is read as its text, whatever the file is called`() {
        val text = "<https://example.org/la/a> <https://example.org/la/b> \"Größe\" .\n"
        val contents = RioCompression.entries.filter { it != RioCompression.BROTLI }.map { it.name to it.compress(text.toByteArray()) } +
            ("none" to text.toByteArray())
        assertEquals(setOf("GZIP", "ZSTD", "DEFLATE", "none"), contents.map { it.first }.toSet())
        for ((compression, bytes) in contents) {
            val file = File(folder, "shop.ttl").apply { writeBytes(bytes) }
            assertEquals(text, ModelFile(file).open().use { it.readAllBytes().toString(Charsets.UTF_8) }, compression)
        }
    }

    @Test
    fun `a file is a ZIP archive by its first bytes, whatever it is called`() {
        val text = "<https://example.org/la/a> a <https://example.org/la/B> .\n".toByteArray()
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use {
            it.putNextEntry(ZipEntry("shop.ttl"))
            it.write(text)
        }
        for (name in listOf("shop.zip", "shop.ttl")) {
            assertTrue(ModelFile(File(folder, name).apply { writeBytes(archive.toByteArray()) }).isZip(), name)
        }
        mapOf(
            "text" to text,
            "gzip" to RioCompression.GZIP.compress(text),
            "zstd" to RioCompression.ZSTD.compress(text),
            "an empty file" to ByteArray(0),
        ).forEach { (content, bytes) ->
            assertFalse(ModelFile(File(folder, "shop.zip").apply { writeBytes(bytes) }).isZip(), content)
        }
    }
}
