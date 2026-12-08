package archi.linked.rdf2docs

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.repository.RepositoryConnection

internal object ResourceProperties {
    private const val SCHEMA = "https://schema.org/"
    private const val DCTERMS = "http://purl.org/dc/terms/"
    private const val SKOS = "http://www.w3.org/2004/02/skos/core#"
    private const val RDFS = "http://www.w3.org/2000/01/rdf-schema#"
    const val TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type"
    const val ADDITIONAL_PROPERTY = "${SCHEMA}additionalProperty"
    val names = setOf("${SKOS}prefLabel", "${SCHEMA}name", "${DCTERMS}title", "${RDFS}label")
    val definitions = setOf("${SKOS}definition", "${SCHEMA}description", "${DCTERMS}description", "${RDFS}comment")

    private val relationshipPredicates = setOf("accesses", "realizes", "serves", "flows", "triggers", "influences",
        "assigned", "assignedTo", "composition", "aggregation", "specialization", "association")
    private val labels = mapOf(
        TYPE to "Type", "${SKOS}prefLabel" to "Name", "${SKOS}altLabel" to "Also called",
        "${SKOS}definition" to "Definition", "${SKOS}notation" to "Identifier",
        "${SCHEMA}name" to "Name", "${SCHEMA}description" to "Description", "${DCTERMS}description" to "Description",
        "${DCTERMS}title" to "Title", "${RDFS}label" to "Label", "${RDFS}comment" to "Comment",
    )
    private val camelCase = Regex("([a-z0-9])([A-Z])")

    fun isDetail(predicate: IRI): Boolean = predicate.stringValue() != ADDITIONAL_PROPERTY &&
        !predicate.localName.startsWith("qualified") && predicate.localName !in relationshipPredicates

    fun label(predicate: IRI): String = labels[predicate.stringValue()] ?: predicate.localName
        .replace(camelCase, "$1 $2").replace('_', ' ').replace('-', ' ').trim().lowercase()
        .replaceFirstChar { it.uppercase() }

    data class Custom(val name: String, val values: List<Value>)

    /** Converters publish these pairs either as owned IRIs or as blank nodes. */
    fun custom(conn: RepositoryConnection, statements: List<Statement>): List<Custom> {
        val name = conn.valueFactory.createIRI(SCHEMA, "name")
        val value = conn.valueFactory.createIRI(SCHEMA, "value")
        return statements.asSequence().filter { it.predicate.stringValue() == ADDITIONAL_PROPERTY }
            .mapNotNull { it.`object` as? Resource }.distinct().mapNotNull { pair ->
                val key = conn.getStatements(pair, name, null, true).use { it.firstOrNull()?.`object`?.stringValue() }
                    ?: return@mapNotNull null
                val values = conn.getStatements(pair, value, null, true).use { result -> result.map { it.`object` }.distinct() }
                Custom(key, values)
            }.sortedBy { it.name }.toList()
    }
}
