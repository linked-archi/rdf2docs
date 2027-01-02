package archi.linked.rdf2docs

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.LoggerFactory
import picocli.CommandLine
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The `generate` command's help and version, its options that turn an output on or off, and a model it refuses. */
class MainCommandTest {

    /** Runs `rdf2docs` with [args] and returns its exit code and what it printed. */
    private fun run(vararg args: String): Pair<Int, String> {
        val out = StringWriter()
        val exit = CommandLine(MainCommand()).setOut(PrintWriter(out)).execute(*args)
        return exit to out.toString()
    }

    @Test
    fun `generate --help prints the command's options and exits with 0, though the required options are not given`() {
        val (exit, out) = run("generate", "--help")
        assertEquals(0, exit, out)
        assertTrue("--metamodels=<folder>" in out, out)
        assertTrue("Missing required options" !in out, out)
    }

    @Test
    fun `generate --version prints the version and exits with 0`() {
        val (exit, out) = run("generate", "--version")
        assertEquals(0, exit, out)
        assertTrue(out.startsWith("rdf2docs "), out)
    }

    @Test
    fun `--ai-context and --html-pages turn their output on without a value, and off with =false`(@TempDir folder: File) {
        val model = File(folder, "shop.trig").apply { writeText(StaticPublishingTest.GRAPH) }

        /** Runs the command with [options] and returns which of its two outputs it wrote. */
        fun written(vararg options: String): Set<String> {
            val site = File(folder, "site").apply { deleteRecursively() }
            val (exit, out) = run(
                "generate", "-i", model.path, "-o", site.path, "--base", StaticPublishingTest.BASE, "--renderer", "built-in", *options,
            )
            assertEquals(0, exit, out)
            return setOf("ai-context.md", "html/index.html").filter { File(site, it).isFile }.toSet()
        }

        val both = setOf("ai-context.md", "html/index.html")
        assertEquals(both, written())
        assertEquals(both, written("--ai-context"))
        assertEquals(both, written("--html-pages"))
        assertEquals(both, written("--ai-context=true", "--html-pages=true"))
        assertEquals(setOf("html/index.html"), written("--ai-context=false"))
        assertEquals(setOf("ai-context.md"), written("--html-pages=false"))
    }

    @Test
    fun `a model in a ZIP archive stops the run with exit code 2 before anything is written`(@TempDir folder: File) {
        val archive = File(folder, "model.zip")
        ZipOutputStream(archive.outputStream()).use {
            it.putNextEntry(ZipEntry("model.ttl"))
            it.write("<https://example.org/la/a> a <https://example.org/la/B> .\n".toByteArray())
        }
        val site = File(folder, "site")
        val messages = ListAppender<ILoggingEvent>().apply { start() }
        val log = LoggerFactory.getLogger(GenerateCommand::class.java) as Logger
        log.addAppender(messages)
        val (exit, out) = try {
            run("generate", "-i", archive.path, "-o", site.path, "--base", "https://example.org/la/")
        } finally {
            log.detachAppender(messages)
        }
        assertEquals(2, exit, out)
        assertEquals(
            listOf(
                "--input ${archive.path}: this is a ZIP archive, which rdf2docs does not read. Unpack it, and give the " +
                    "path of the unpacked model file.",
            ),
            messages.list.map { it.formattedMessage },
        )
        assertFalse(site.exists(), "something was written")
    }
}
