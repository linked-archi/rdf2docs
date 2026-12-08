package archi.linked.rdf2docs

import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.eclipse.rdf4j.rio.WriterConfig
import org.eclipse.rdf4j.rio.helpers.BasicWriterSettings
import java.io.StringWriter

/** The resource's facts and their original graph membership, including any parts of the resource. */
internal class ResourceFacts(source: List<Statement>) {
    private val occurrences = source.groupBy { Triple(it.subject, it.predicate, it.`object`) }.values
    private val graphs = source.map { it.context }.distinct().sortedWith(compareBy({ it != null }, { it?.stringValue() }))

    val statements = occurrences.map { it.first() }

    fun graphData(labelOf: (Resource) -> String): String {
        val indices = graphs.withIndex().associate { it.value to it.index }
        // Every triple belongs to one block, even when it occurs in several graphs.
        val blocks = if (graphs.size <= 1) emptyMap() else occurrences.groupBy(
            { group -> group.mapTo(sortedSetOf()) { indices.getValue(it.context) } },
            { group -> group.first() },
        )
        val config = WriterConfig().set(BasicWriterSettings.INLINE_BLANK_NODES, false)
        return buildString {
            append("{\"graphs\":[")
            graphs.forEachIndexed { index, graph ->
                if (index > 0) append(',')
                val label = if (graph == null) "Default graph" else labelOf(graph)
                append("{\"label\":").append(SiteAssets.js(label)).append(",\"iri\":")
                append(graph?.let { SiteAssets.js(it.toString()) } ?: "null").append('}')
            }
            append("],\"blocks\":[")
            blocks.entries.forEachIndexed { index, (membership, statements) ->
                if (index > 0) append(',')
                val text = StringWriter().also { Rio.write(statements, it, RDFFormat.TURTLE, config) }.toString()
                append("{\"graphs\":").append(membership.joinToString(",", "[", "]")).append(",\"text\":")
                append(SiteAssets.js(text.trim())).append('}')
            }
            append("]}")
        }
    }
}
