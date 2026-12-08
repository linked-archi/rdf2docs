package archi.linked.rdf2docs

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.repository.RepositoryConnection
import java.io.File

/** Search facts loaded when the tree's filter options are opened. Basic tree search uses tree.js alone. */
internal object TreeSearchData {
    fun generate(conn: RepositoryConnection, ns: Namespaces, subjects: Map<String, HtmlPageGenerator.SubjectInfo>, outputDir: File) {
        val concepts = subjects.values.filter { it.kind in HtmlPageGenerator.CONCEPT_KINDS }
        val conceptIris = concepts.mapTo(hashSetOf()) { it.iri }
        fun conceptSet(query: String): Set<String> = conn.prepareTupleQuery(query).evaluate().use { result ->
            result.mapNotNull { it.getValue("concept")?.stringValue()?.takeIf(conceptIris::contains) }.toSet()
        }
        val inViews = conceptSet("""
            PREFIX vis: <${ns.coreVis}>
            SELECT DISTINCT ?concept WHERE {
                ?shape vis:view ?view .
                ?shape (vis:archElement|vis:archRelationship) ?concept .
            }
        """.trimIndent())
        val findings = conceptSet("""
            PREFIX sh: <http://www.w3.org/ns/shacl#>
            SELECT DISTINCT ?concept WHERE { ?report sh:result/sh:focusNode ?concept }
        """.trimIndent())

        // Property keys and labels are shared across concepts. Linked values keep both their RDF value and display name.
        val propertyIds = linkedMapOf("name" to 0, "definition" to 1)
        val propertyLabels = mutableListOf("Name", "Definition")
        fun property(key: String, label: String) = propertyIds.getOrPut(key) {
            propertyLabels.add(label)
            propertyLabels.lastIndex
        }
        val j = SiteAssets::js
        fun encodeValue(value: Value): String {
            val raw = value.stringValue()
            val label = (value as? IRI)?.let { subjects[raw]?.label }
            return if (label == null || label == raw) j(raw) else "[${j(raw)},${j(label)}]"
        }
        val json = StringBuilder("{\"values\":{")
        var first = true
        for (concept in concepts) {
            val statements = conn.getStatements(conn.valueFactory.createIRI(concept.iri), null, null, true).use { it.toList() }
            val properties = linkedMapOf<Int, MutableSet<Value>>()
            for (statement in statements) {
                val value = statement.`object`
                if (value !is IRI && value !is Literal) continue
                val predicate = statement.predicate
                val iri = predicate.stringValue()
                if (iri == ResourceProperties.TYPE || !ResourceProperties.isDetail(predicate)) continue
                val id = when (iri) {
                    in ResourceProperties.names -> 0
                    in ResourceProperties.definitions -> 1
                    else -> property(iri, ResourceProperties.label(predicate))
                }
                properties.getOrPut(id) { linkedSetOf() }.add(value)
            }
            for ((name, values) in ResourceProperties.custom(conn, statements)) {
                if (values.isNotEmpty()) properties.getOrPut(property("${ResourceProperties.ADDITIONAL_PROPERTY} $name", name)) {
                    linkedSetOf()
                }.addAll(values)
            }
            if (properties.isEmpty()) continue
            if (!first) json.append(',')
            first = false
            json.append(j(concept.iri)).append(":{")
            properties.entries.forEachIndexed { index, (id, values) ->
                if (index > 0) json.append(',')
                json.append('"').append(id).append("\":[")
                    .append(values.map(::encodeValue).distinct().joinToString(",")).append(']')
            }
            json.append('}')
        }
        fun strings(values: Iterable<String>) = values.joinToString(",", "[", "]", transform = j)
        json.append("},\"properties\":").append(strings(propertyLabels))
            .append(",\"inViews\":").append(strings(inViews))
            .append(",\"findings\":").append(strings(findings)).append('}')
        SiteAssets.writeData(outputDir, "tree-search", "LA_TREE_SEARCH", json.toString())
    }
}
