package archi.linked.rdf2docs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The folders on the index page. What is in a folder can be stated from either end: by the folder, in its ordered list
 * (`schema:itemListElement`), or by the member (`dcterms:isPartOf`). The converters write both, and la-gram writes only
 * the member's statement.
 */
class IndexFoldersTest {

    @TempDir
    lateinit var out: File

    /** Generates the site of a model with five roles, which are in the folders that [folders] states. */
    private fun generate(folders: String) {
        val roles = listOf("Auditor", "Buyer", "Carrier", "Dealer", "Expert").joinToString("\n") {
            "<element/${it.lowercase()}> a am:Role, arch:Element, arch:ModelConcept ; skos:prefLabel \"$it\" ; arch:inModel <model> ."
        }
        val repository = StaticPublishingTest.repositoryOf(
            """
            @prefix arch: <https://meta.linked.archi/core#> .
            @prefix am: <https://meta.linked.archi/archimate4/onto#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix schema: <https://schema.org/> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            @base <${StaticPublishingTest.BASE}> .
            <model> a arch:Model ; skos:prefLabel "Trade" .
            $roles
            $folders
            """.trimIndent(),
        )
        try { HtmlPageGenerator.generate(repository, StaticPublishingTest.BASE, out, StaticPublishingTest.NS) } finally { repository.shutDown() }
    }

    /** The sections of *By folder*, one line for each: its heading with its number, or a member, indented by depth. */
    private fun byFolder(): String {
        val html = File(out, "index.html").readText().substringAfter("id=\"by-folder\"").substringBefore("id=\"by-type\"")
        val parts = Regex("""(<section )|(</section>)|<summary>(?:📁 )?([^<]+)<span class="count">(\d+)</span>|<td data-sort="([^"]+)">""")
        var depth = -1
        return parts.findAll(html).mapNotNull {
            val (opened, closed, heading, number, member) = it.destructured
            when {
                opened.isNotEmpty() -> { depth++; null }
                closed.isNotEmpty() -> { depth--; null }
                heading.isNotEmpty() -> "  ".repeat(depth) + "$heading $number"
                else -> "  ".repeat(depth + 1) + member
            }
        }.joinToString("\n")
    }

    @Test
    fun `an element that says it is part of a folder is listed there, after those that the folder lists`() {
        generate(
            """
            <folder/people> a arch:Folder ; schema:name "People" ; dcterms:isPartOf <model> ;
                schema:itemListElement [ schema:item <element/carrier> ; schema:position 2 ],
                    [ schema:item <element/dealer> ; schema:position 1 ], [ schema:item <element/buyer> ] .
            <element/expert> dcterms:isPartOf <folder/people> .
            <element/auditor> dcterms:isPartOf <folder/people> .
            <element/carrier> dcterms:isPartOf <folder/people> .
            """,
        )
        assertEquals(
            """
            People 5
              Dealer
              Carrier
              Buyer
              Auditor
              Expert
            Models 1
              Trade
            """.trimIndent(),
            byFolder(),
        )
        // The graph's filter by folder has the same members.
        val graph = File(out, "_assets/data/graph.js").readText().substringAfter("\"folders\":")
        assertEquals(listOf("dealer", "carrier", "buyer", "auditor", "expert"), Regex("""element\\?/(\w+)""").findAll(graph).map { it.groupValues[1] }.toList())
    }

    @Test
    fun `a folder that only its parent lists is shown once, in its parent`() {
        generate(
            """
            <folder/people> a arch:Folder ; schema:name "People" ;
                schema:itemListElement [ schema:item <folder/partners> ; schema:position 1 ] .
            <folder/partners> a arch:Folder ; schema:name "Partners" .
            <element/dealer> dcterms:isPartOf <folder/partners> .
            """,
        )
        assertEquals(
            """
            People 1
              Partners 1
                Dealer
            Models 1
              Trade
            Unorganised 4
              Auditor
              Buyer
              Carrier
              Expert
            """.trimIndent(),
            byFolder(),
        )
    }

    @Test
    fun `folders that list each other do not stop the run, and their members are still listed`() {
        generate(
            """
            <folder/people> a arch:Folder ; schema:name "People" ;
                schema:itemListElement [ schema:item <folder/partners> ; schema:position 1 ], [ schema:item <element/buyer> ; schema:position 2 ] .
            <folder/partners> a arch:Folder ; schema:name "Partners" ;
                schema:itemListElement [ schema:item <folder/people> ; schema:position 1 ] .
            """,
        )
        assertTrue("Unorganised 5" in byFolder(), byFolder())
    }

    @Test
    fun `a folder that is stated to be in itself is at the top`() {
        generate(
            """
            <folder/people> a arch:Folder ; schema:name "People" ; dcterms:isPartOf <folder/people> ;
                schema:itemListElement [ schema:item <folder/people> ; schema:position 1 ] .
            <element/buyer> dcterms:isPartOf <folder/people> .
            """,
        )
        assertTrue(byFolder().startsWith("People 1\n  Buyer\nModels 1"), byFolder())
    }
}
