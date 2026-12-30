package archi.linked.rdf2docs.notation

import org.eclipse.rdf4j.model.IRI
import java.text.Collator
import java.text.RuleBasedCollator
import java.util.Locale

/**
 * An annotation layer of the model (`arch-vis:Overlay`): a named set of notes, shapes and lines drawn over the model's
 * diagrams, and of highlights, which are styles laid over what is in a diagram. None of it is part of a diagram.
 */
data class AnnotationLayer(val iri: String, val name: String)

/** The annotation layers of the model, by view. */
class AnnotationLayers(private val t: Triples, private val labels: ModelLabels) {

    /**
     * Returns the layers that a view's nodes and lines, and the styles laid over them, say they are in. The list is
     * sorted as la-gram lists the layers: by name, and by IRI where two have the same name. la-gram draws the first one
     * on top.
     */
    fun of(viewIri: String): List<AnnotationLayer> {
        val drawn = t.subjects(NS.VIS + "view", iri(viewIri))
        val highlights = drawn.flatMap { t.subjects(NS.VIS + "styleFor", it) }
        return (drawn + highlights).flatMap { t.objects(it, NS.VIS + "inOverlay") }.filterIsInstance<IRI>().map { it.stringValue() }.distinct()
            .map { AnnotationLayer(it, labels.nameOf(it)?.takeIf(String::isNotBlank) ?: words(it)) }
            .sortedWith(compareBy(BY_NAME, AnnotationLayer::name).thenBy(AnnotationLayer::iri))
    }

    /** The name la-gram gives a layer that has none: the last part of its IRI, `RiskReview` or `risk-review`, in words. */
    private fun words(iri: String) =
        localName(iri).substringAfterLast(':').replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").replace(Regex("[-_\\s]+"), " ").trim()

    companion object {
        /** The signs before the digits and the letters, in the order in which browsers sort them. */
        private const val SIGNS = " _-–—,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$"

        /**
         * Sorts names as la-gram does, with the English collation of browsers, for the names people use. Java's own
         * collation ignores spaces and hyphens and has the signs in another order, so its rules are given that part anew.
         */
        private val COLLATOR: Collator = run {
            val rules = (Collator.getInstance(Locale.ENGLISH) as RuleBasedCollator).rules
            val signs = SIGNS.map { "<'$it'" }.joinToString("")
            RuleBasedCollator(rules.substringBefore("<'_'") + signs + "<0" + rules.substringAfter("<0"))
        }

        private val NUMBER = Regex("0*([0-9]+)")

        /** Compares names with the numbers in them as numbers, so that *Sprint 2* comes before *Sprint 10*. */
        private val BY_NAME = Comparator<String> { a, b ->
            fun padded(name: String) = NUMBER.replace(name) { it.groupValues[1].padStart(20, '0') }
            COLLATOR.compare(padded(a), padded(b))
        }
    }
}
