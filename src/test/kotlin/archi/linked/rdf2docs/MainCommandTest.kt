package archi.linked.rdf2docs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import picocli.CommandLine
import java.io.PrintWriter
import java.io.StringWriter

/** The help and version options of the `generate` command. */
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
}
