package archi.linked.rdf2docs

import org.eclipse.rdf4j.repository.Repository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The links of a site when some IRIs under its base have no page: resources whose IRIs have a fragment, and the terms of
 * the model's own vocabulary. The site shows their names without a link.
 */
class SiteLinksTest {

    @TempDir
    lateinit var out: File

    private lateinit var repository: Repository
    private lateinit var result: HtmlPageGenerator.GenerationResult
    private val html get() = File(out, "html")

    @BeforeEach
    fun generate() {
        repository = StaticPublishingTest.repositoryOf(StaticPublishingTest.GRAPH + "\n" + WITHOUT_PAGE)
        html.mkdirs()
        result = HtmlPageGenerator.generate(repository, BASE, html, StaticPublishingTest.NS)
    }

    @AfterEach
    fun shutDown() = repository.shutDown()

    private fun page(path: String): String = File(html, "$path/index.html").readText()
    private fun data(name: String): String = File(html, "_assets/data/$name.js").readText()

    @Test
    fun `every link of the pages and of the data their scripts read opens a file`() {
        assertEquals(setOf(METAMODEL, CART, RELATIONSHIP), result.skipped.map { it.iri }.toSet())
        val pages = html.walk().filter { it.extension == "html" }.toList()
        val fromPages = pages.flatMap { page -> linksOf(page).map { page to it } }
        // The scripts build their links from these addresses, which are relative to the root of the site.
        val fromData = listOf("tree", "graph", "model").flatMap { name ->
            PAGE_ADDRESS.findAll(data(name)).map { File(html, "$name.html") to it.groupValues[1] }
        }
        assertTrue(fromPages.size > 100 && fromData.size > 30, "${fromPages.size} links in pages, ${fromData.size} in data")
        val broken = (fromPages + fromData).filterNot { (page, link) ->
            val path = PagePaths.decode(link.substringBefore('#'))
            path.isEmpty() || File(page.parentFile, path).isFile
        }
        assertEquals(emptyList<String>(), broken.map { (page, link) -> "${page.relativeTo(html)}: $link" })
    }

    @Test
    fun `the index names a resource without a page, with its IRI on hover`() {
        val index = File(html, "index.html").readText()
        assertTrue("""<span title="$METAMODEL">Shop metamodel</span>""" in index)
        assertTrue("""<span title="$CART">Cart</span>""" in index)
        assertFalse(""">Cart</a>""" in index)
    }

    @Test
    fun `a page names a related resource without a page, and does not offer to open an unnamed relationship`() {
        val web = page("model/shop/element/web")
        assertTrue("""<span title="$CART">Cart</span>""" in web, "the related element is not named")
        val rows = web.lines().filter { "data-row-type" in it && "Cart" in it }
        assertEquals(1, rows.size, "the relationship to the element without a page has one row")
        assertFalse("open" in rows.single(), rows.single())
        // The relationship that has a page keeps its link.
        assertTrue("""title="${BASE}model/shop/relationship/r1">open</a>""" in web)
    }

    @Test
    fun `a property and a type of the model's own vocabulary are named without a link`() {
        val web = page("model/shop/element/web")
        assertTrue("""<span title="${BASE}vocab#level">ex:level</span>""" in web, "the property is not named")
        assertTrue("""title="${BASE}vocab#WebFrontEnd">ex:WebFrontEnd</span>""" in web, "the type is not named")
        // A term outside the base keeps the link to its definition.
        assertTrue("""<a href="https://meta.linked.archi/core#inModel" target="_blank">""" in web)
    }

    @Test
    fun `the tree, the graph and the data pages hold the name of a resource without a page, and no address`() {
        assertTrue("""["$CART","Cart",null,""" in data("tree"))
        assertTrue(""""$CART":[null,"Cart",""" in data("model"))
        val node = data("graph").substringAfter("""{"id":"$CART","label":"Cart",""").substringBefore('}')
        assertTrue(""""href":null""" in node, node)
        val edge = data("graph").substringAfter(""""source":"${BASE}model/shop/element/web","target":"$CART",""").substringBefore('}')
        assertTrue(""""href":null""" in edge, edge)
    }

    @Test
    fun `the AI context gives the page of a resource only if it has one`() {
        val file = File(out, "ai-context.md")
        AiContextGenerator.generate(repository, BASE, file, "https://docs.example.org/shop/", StaticPublishingTest.NS)
        val shop = File(out, "ai-context/model-shop.md").readText()
        fun entry(iri: String) = shop.substringAfter("- **IRI**: `$iri`").substringBefore("- **IRI**:")
        assertTrue("- **Data Model**: https://docs.example.org/shop/model/shop/element/web/index.html\n" in entry("${BASE}model/shop/element/web"))
        assertTrue("- **Type**: ApplicationFunction" in entry(CART), "the resource without a page has no entry")
        assertFalse("Data Model" in entry(CART), entry(CART))
    }

    /**
     * The addresses of the links in [page] that are relative or under the base. What the page shows as text, such as its
     * Turtle, has no links.
     */
    private fun linksOf(page: File): List<String> {
        val body = page.readText().replace(Regex("""<script\b[\s\S]*?</script>|<pre\b[\s\S]*?</pre>"""), "")
        return LINK.findAll(body).map { it.groupValues[1].replace("&amp;", "&") }
            .filter { "://" !in it || it.startsWith(BASE) }.toList()
    }

    private companion object {
        const val BASE = StaticPublishingTest.BASE
        const val METAMODEL = "${BASE}model/shop/metamodel#"
        const val CART = "${BASE}model/shop/element/web#cart"
        const val RELATIONSHIP = "${BASE}model/shop/element/web#serves-cart"

        val LINK = Regex("""<a\b[^>]*?\s(?:xlink:)?href="([^"]*)"""")
        val PAGE_ADDRESS = Regex(""""([^"\s]*index\.html[^"\s]*)"""")

        /**
         * A metamodel, an element and an unnamed relationship to it, each with a fragment in its IRI, and a property and
         * a type of the model's own vocabulary.
         */
        val WITHOUT_PAGE = """
            @prefix ex: <https://example.org/la/vocab#> .
            <model/shop/graph/more> {
                <model/shop/element/web> a ex:WebFrontEnd ; ex:level "2" .
                <model/shop/metamodel#> a owl:Ontology, arch:Metamodel ; skos:prefLabel "Shop metamodel"@en .
                <model/shop/element/web#cart> a am:ApplicationFunction, arch:Element, arch:ModelConcept ;
                    skos:prefLabel "Cart"@en ; arch:inModel <model/shop/model> .
                <model/shop/element/web#serves-cart> a am:Serving, arch:QualifiedRelationship, arch:ModelConcept ;
                    arch:source <model/shop/element/web> ; arch:target <model/shop/element/web#cart> ;
                    arch:inModel <model/shop/model> .
            }
        """.trimIndent()
    }
}
