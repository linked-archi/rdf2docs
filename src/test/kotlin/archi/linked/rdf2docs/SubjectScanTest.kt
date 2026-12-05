package archi.linked.rdf2docs

import archi.linked.rdf2docs.HtmlPageGenerator.ResourceKind
import archi.linked.rdf2docs.StaticPublishingTest.Companion.BASE
import archi.linked.rdf2docs.StaticPublishingTest.Companion.NS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The subject scan reads statement by statement what one SPARQL query read, and gives what the query gave: the
 * subjects under the base in IRI order; a subject's types sorted by IRI and its least literal label or name, as the
 * query's ORDER BY left its rows; a member by `arch:inModel`, by a folder's entry or by `dcterms:isPartOf` a folder;
 * a relationship by its `arch:source`; a documentation section by `schema:subjectOf`; a former name by
 * `dcterms:isReplacedBy`.
 */
class SubjectScanTest {

    @Test
    fun `reads the subjects under the base as the subject query read them`() {
        val repository = StaticPublishingTest.repositoryOf(
            """
            @prefix arch: <https://meta.linked.archi/core#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix schema: <https://schema.org/> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            @prefix o: <https://example.org/onto#> .
            @base <https://example.org/la/> .

            <model/m/graph/model> {
                <z-element> a o:Zeta, o:Alpha ;
                    arch:inModel <model/m> ;
                    skos:prefLabel "Zulu"@en, "Alpha"@de ;
                    schema:subjectOf <section> .
                <folder> a arch:Folder ; schema:itemListElement <folder/entry> .
                <folder/entry> schema:item <listed> .
                <listed> skos:prefLabel "Listed" .
                <part> dcterms:isPartOf <folder> .
                <relationship> arch:source <z-element> ; arch:target <listed> .
                <section> schema:name "b-file", "a-file" .
                <old-name> dcterms:isReplacedBy <z-element> .
            }
            <https://example.org/elsewhere/thing> arch:inModel <model/m> .
            """.trimIndent(),
        )
        val subjects = repository.connection.use { HtmlPageGenerator.querySubjects(it, BASE, NS) }
            .mapKeys { it.key.removePrefix(BASE) }

        // The folder and its entry are parts, with no page; the thing outside the base is not scanned.
        assertEquals(
            listOf(
                "listed" to ResourceKind.ELEMENT,
                "old-name" to ResourceKind.FORMER_NAME,
                "part" to ResourceKind.ELEMENT,
                "relationship" to ResourceKind.RELATIONSHIP,
                "section" to ResourceKind.DOCUMENTATION,
                "z-element" to ResourceKind.ELEMENT,
            ),
            subjects.map { (iri, info) -> iri to info.kind },
        )
        val element = subjects.getValue("z-element")
        assertEquals(listOf("Alpha", "Zeta"), element.types.toList())
        assertEquals("Alpha", element.label)
        assertEquals("a-file", subjects.getValue("section").label)
        assertNull(subjects.getValue("relationship").label)
    }
}
