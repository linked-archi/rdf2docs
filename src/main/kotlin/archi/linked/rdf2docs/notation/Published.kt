package archi.linked.rdf2docs.notation

import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URISyntaxException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Files the notation publishes at meta.linked.archi, read when a drawing needs their content rather than a link to
 * them: a decoration's symbol, drawn inside a line's marker in the line's colour. Each is read once a run; when
 * meta.linked.archi cannot be reached, none is read again, and the drawing uses its built-in geometry, which draws
 * the same decorations.
 */
object Published : PublishedFiles({ request -> client.send(request, HttpResponse.BodyHandlers.ofString()) })

private val client: HttpClient by lazy {
    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NORMAL).build()
}

/** What [Published] does, sending its requests with [send]. A test gives a function that answers without a network. */
open class PublishedFiles internal constructor(private val send: (HttpRequest) -> HttpResponse<String>) {
    private val log = LoggerFactory.getLogger(Published::class.java)
    private val texts = ConcurrentHashMap<String, Optional>()
    private val unreachable = AtomicBoolean()

    private class Optional(val text: String?)

    private val served = ConcurrentHashMap<String, Boolean>()

    /**
     * Whether meta.linked.archi serves [iri]: false when it answers that it has no such file, so that a page does not
     * show a broken picture — as la-gram takes away a badge whose picture does not load — and true when it serves it,
     * when it is no IRI of meta.linked.archi's, or when meta.linked.archi cannot be asked.
     */
    fun serves(iri: String): Boolean {
        if (!iri.startsWith(NS.META) || unreachable.get()) return true
        return served.computeIfAbsent(iri) {
            val status = ask("HEAD", iri)?.statusCode()
            val missing = status == 404 || status == 410
            if (missing) log.info("meta.linked.archi has no {}: not shown", iri)
            !missing
        }
    }

    /** The text of a published file, or null when it is not one, cannot be read, or meta.linked.archi is unreachable. */
    fun text(iri: String): String? {
        if (!iri.startsWith(NS.META) || unreachable.get()) return null
        return texts.computeIfAbsent(iri) { Optional(ask("GET", iri)?.takeIf { it.statusCode() == 200 }?.body()) }.text
    }

    /**
     * Returns what meta.linked.archi answers when it is asked for [iri]. Returns null when it does not answer, and then
     * asks for nothing more in this run. Several threads can find that out at the same time, but the run says it once.
     * Also returns null, without asking, for an IRI that is not a valid URI, such as one with a space.
     */
    private fun ask(method: String, iri: String): HttpResponse<String>? {
        val address = try { URI(iri) } catch (e: URISyntaxException) { return null }
        return try {
            send(HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(5)).method(method, HttpRequest.BodyPublishers.noBody()).build())
        } catch (e: Exception) {
            if (unreachable.compareAndSet(false, true)) {
                log.info(
                    "meta.linked.archi cannot be reached ({}). Its pictures are linked without checking that they exist, " +
                        "and the line ends that rdf2docs itself draws have a built-in shape.",
                    e.javaClass.simpleName,
                )
            }
            null
        }
    }
}
