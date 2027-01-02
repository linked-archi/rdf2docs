package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.PublishedFiles
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.net.ConnectException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** What a run does when it cannot ask meta.linked.archi for a file. */
class PublishedTest {

    private val picture = "https://meta.linked.archi/archimate4/icons/node.svg"
    private val symbol = "https://meta.linked.archi/archimate4/icons/decorations/arrow.svg"

    @Test
    fun `two threads that find out at the same time report it once, and nothing more is asked`() {
        val asked = AtomicInteger()
        val bothAsked = CyclicBarrier(2)
        val files = PublishedFiles {
            asked.incrementAndGet()
            bothAsked.await(10, TimeUnit.SECONDS)
            throw ConnectException()
        }
        val messages = logged {
            val served = CompletableFuture.supplyAsync { files.serves(picture) }
            val text = CompletableFuture.supplyAsync { files.text(symbol) }
            assertTrue(served.get(20, TimeUnit.SECONDS), "a picture that cannot be checked is not linked")
            assertNull(text.get(20, TimeUnit.SECONDS))

            assertTrue(files.serves("https://meta.linked.archi/archimate4/icons/goal.svg"))
            assertNull(files.text("https://meta.linked.archi/archimate4/icons/decorations/diamond.svg"))
        }
        assertEquals(2, asked.get())
        assertEquals(
            listOf(
                "meta.linked.archi cannot be reached (ConnectException). Its pictures are linked without checking that " +
                    "they exist, and the line ends that rdf2docs itself draws have a built-in shape.",
            ),
            messages,
        )
    }

    @Test
    fun `an address that is not a valid URI is not asked for, and the others still are`() {
        val asked = mutableListOf<String>()
        val files = PublishedFiles { request ->
            asked.add("${request.method()} ${request.uri()}")
            throw ConnectException()
        }
        assertTrue(files.serves("https://meta.linked.archi/archimate4/icons/my icon.svg"))
        assertNull(files.text("https://meta.linked.archi/archimate4/icons/my icon.svg"))
        assertEquals(emptyList<String>(), asked)
        assertTrue(files.serves(picture))
        assertEquals(listOf("HEAD $picture"), asked)
    }

    /** Runs [block] and returns the messages that it logged. */
    private fun logged(block: () -> Unit): List<String> {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        root.addAppender(appender)
        try {
            block()
            return appender.list.map { it.formattedMessage }
        } finally {
            root.detachAppender(appender)
        }
    }
}
