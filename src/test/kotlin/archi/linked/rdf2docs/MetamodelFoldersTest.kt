package archi.linked.rdf2docs

import archi.linked.rdf2docs.notation.MetamodelFolders
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files

/**
 * How the folders given with `--metamodels` are read, and which of their metamodels a model is drawn with: the cases
 * the Cloud Platform folder of [CustomMetamodelTest] does not have.
 */
class MetamodelFoldersTest {

    @TempDir
    lateinit var dir: File

    private val prefixes = """
        @prefix owl:  <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
        @prefix arch: <https://meta.linked.archi/core#> .

    """.trimIndent()

    private fun write(folder: File, path: String, text: String) {
        File(folder, path).apply { parentFile.mkdirs() }.writeText(text)
    }

    /** A metamodel of its own manifest and ontology, under `https://acme.example/{name}/`, its ontology importing [imports]. */
    private fun metamodel(folder: File, name: String, type: String, vararg imports: String) {
        write(folder, "$name/$name-metamodel.ttl", prefixes + """
            <https://acme.example/$name/metamodel#> a owl:Ontology .
            <https://acme.example/$name/metamodel#${name.uppercase()}> a arch:Metamodel ;
                skos:prefLabel "${name.uppercase()}" ;
                arch:modelConcepts <https://acme.example/$name/onto#> .
        """.trimIndent())
        write(folder, "$name/$name-onto.ttl", prefixes + """
            <https://acme.example/$name/onto#> a owl:Ontology ${imports.joinToString("") { "; owl:imports <$it>" }} .
            <https://acme.example/$name/onto#$type> a owl:Class ; rdfs:subClassOf arch:Element ; skos:prefLabel "$type" .
        """.trimIndent())
    }

    private val a = "https://acme.example/a/metamodel#A"
    private val b = "https://acme.example/b/metamodel#B"
    private val thing = "https://acme.example/a/onto#Thing"
    private val widget = "https://acme.example/b/onto#Widget"

    @Test
    fun `an extension of the metamodel a model uses is not chosen with it, from one folder or from two`() {
        val one = File(dir, "one")
        metamodel(one, "a", "Thing")
        metamodel(one, "b", "Widget", "https://acme.example/a/onto#")
        val two = listOf(File(dir, "base"), File(dir, "extension"))
        metamodel(two[0], "a", "Thing")
        metamodel(two[1], "b", "Widget", "https://acme.example/a/onto#")

        for (folders in listOf(MetamodelFolders.read(listOf(one)), MetamodelFolders.read(two))) {
            // The model uses the base's type only, declaring the base, or declaring nothing.
            assertEquals(listOf(a), folders.select(setOf(thing, a), listOf(a)).metamodels)
            assertEquals(listOf(a), folders.select(setOf(thing), emptyList()).metamodels)
            // A model on the extension has the extension, and through its import the base's ontology to read.
            val extension = folders.select(setOf(widget), emptyList())
            assertEquals(listOf(b), extension.metamodels)
            assertEquals(listOf("b/b-metamodel.ttl", "b/b-onto.ttl", "a/a-onto.ttl"), extension.documents.map { it.path })
        }
    }

    @Test
    fun `a declared metamodel does not bring another manifest of its namespace with it`() {
        val folder = File(dir, "shared")
        for ((name, type) in listOf("a" to "Thing", "b" to "Widget")) {
            write(folder, "metamodels-$name.ttl", prefixes + """
                <https://acme.example/metamodels#${name.uppercase()}> a arch:Metamodel ;
                    skos:prefLabel "${name.uppercase()}" ;
                    arch:modelConcepts <https://acme.example/$name/onto#> .
            """.trimIndent())
            write(folder, "$name-onto.ttl", prefixes + """
                <https://acme.example/$name/onto#> a owl:Ontology .
                <https://acme.example/$name/onto#$type> a owl:Class ; skos:prefLabel "$type" .
            """.trimIndent())
        }
        val folders = MetamodelFolders.read(listOf(folder))
        val declared = "https://acme.example/metamodels#A"
        assertEquals(listOf(declared), folders.select(setOf(thing, declared), listOf(declared)).metamodels)
    }

    @Test
    fun `a file is read by its last extension only, so a backup or a compressed copy is left out`() {
        val folder = File(dir, "backups")
        metamodel(folder, "a", "Thing")
        // What a merge tool leaves, and a compressed copy: neither is Turtle, and neither stops the run.
        write(folder, "a/a-onto.ttl.orig", "<<<<<<< HEAD\nnot Turtle\n=======\n>>>>>>> theirs\n")
        File(folder, "a/a-onto.ttl.gz").writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0))
        write(folder, "a/A-NOTATION.TTL", prefixes + "<https://acme.example/a/notation#> a owl:Ontology .\n")
        val read = MetamodelFolders.read(listOf(folder)).folders.single()
        assertEquals(listOf("a/A-NOTATION.TTL", "a/a-metamodel.ttl", "a/a-onto.ttl"), read.documents.map { it.path })
    }

    @Test
    fun `a symbolic link in a folder is left out with a warning, and nothing it points to is read`() {
        val folder = File(dir, "linked")
        metamodel(folder, "a", "Thing")
        val outside = File(dir, "outside").apply { mkdirs() }
        File(outside, "secret.svg").writeText("""<svg xmlns="http://www.w3.org/2000/svg"/>""")
        metamodel(outside, "b", "Widget")
        try {
            Files.createSymbolicLink(File(folder, "a/icons/thing.svg").apply { parentFile.mkdirs() }.toPath(), File(outside, "secret.svg").toPath())
            Files.createSymbolicLink(File(folder, "b").toPath(), File(outside, "b").toPath())
        } catch (e: Exception) {
            assumeTrue(false, "symbolic links cannot be made here: ${e.message}")
        }
        val (folders, messages) = logged { MetamodelFolders.read(listOf(folder)) }
        val read = folders.folders.single()
        assertEquals(listOf("a/a-metamodel.ttl", "a/a-onto.ttl"), read.documents.map { it.path })
        assertEquals(emptySet<String>(), read.images)
        assertNull(folders.fileOf(MetamodelFolders.Image(1, "a/icons/thing.svg")))
        assertEquals(
            listOf(
                "--metamodels ${folder.path}: a/icons/thing.svg is a symbolic link, and is left out",
                "--metamodels ${folder.path}: b is a symbolic link, and is left out",
            ),
            messages(Level.WARN),
        )
    }

    @Test
    fun `a hidden file or folder is left out, with a warning when it has a document or an image`() {
        val folder = File(dir, ".metamodels")
        metamodel(folder, "a", "Thing")
        metamodel(folder, ".b", "Widget")
        write(folder, ".b/icons/widget.svg", """<svg xmlns="http://www.w3.org/2000/svg"/>""")
        write(folder, "a/icons/.thing.svg", """<svg xmlns="http://www.w3.org/2000/svg"/>""")
        write(folder, "a/.a-notation.owl", "")
        // Nothing in these would be read if they were not hidden. macOS writes the last one beside a-onto.ttl on a disk
        // that cannot keep the file's metadata.
        write(folder, ".git/HEAD", "ref: refs/heads/main")
        write(folder, ".DS_Store", "")
        write(folder, "a/.a-onto.ttl.swp", "")
        write(folder, "a/._a-onto.ttl", "")

        val (folders, messages) = logged { MetamodelFolders.read(listOf(folder)) }
        val read = folders.folders.single()
        assertEquals(listOf("a/a-metamodel.ttl", "a/a-onto.ttl"), read.documents.map { it.path })
        assertEquals(emptySet<String>(), read.images)
        assertEquals(
            listOf(
                "--metamodels ${folder.path}: .b is hidden, and is left out",
                "--metamodels ${folder.path}: a/.a-notation.owl is hidden, and is left out",
                "--metamodels ${folder.path}: a/icons/.thing.svg is hidden, and is left out",
            ),
            messages(Level.WARN),
        )
    }

    @Test
    fun `an SVG that could run a script when opened by itself is left out with a warning`() {
        val folder = File(dir, "scripted")
        metamodel(folder, "a", "Thing")
        val svg = "http://www.w3.org/2000/svg"
        val icons = mapOf(
            "script.svg" to """<svg xmlns="$svg"><script>alert(1)</script></svg>""",
            "handler.svg" to """<svg xmlns="$svg" onload="alert(1)"><rect width="1" height="1"/></svg>""",
            "link.svg" to """<svg xmlns="$svg" xmlns:xlink="http://www.w3.org/1999/xlink"><a xlink:href=" java&#x09;script:alert(1)"><rect width="1" height="1"/></a></svg>""",
            "entity.svg" to """<!DOCTYPE svg [<!ENTITY go "javascript:alert(1)">]><svg xmlns="$svg"><a href="&go;"/></svg>""",
            "animated.svg" to """<svg xmlns="$svg"><rect width="1" height="1"><set attributeName="onmouseover" to="alert(1)"/></rect></svg>""",
            "frame.svg" to """<svg xmlns="$svg"><foreignObject width="1" height="1"><iframe xmlns="http://www.w3.org/1999/xhtml" srcdoc="x"/></foreignObject></svg>""",
            "styled.svg" to """<?xml-stylesheet type="text/xsl" href="style.xsl"?><svg xmlns="$svg"/>""",
            // WebKit applies a style sheet named inside the DOCTYPE too, and XSLT can write a script.
            "subset.svg" to """<!DOCTYPE svg [<?xml-stylesheet type="text/xsl" href="style.xsl"?>]><svg xmlns="$svg"/>""",
            "xslt.svg" to """<xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"><xsl:template match="/"><svg xmlns="$svg"/></xsl:template></xsl:stylesheet>""",
            "broken.svg" to """<svg xmlns="$svg"><rect></svg>""",
            // What drawing programs write: a DOCTYPE naming SVG 1.1's DTD, which is not read, and text in a foreignObject.
            "drawn.svg" to """<?xml version="1.0"?><!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd">""" +
                """<svg xmlns="$svg" width="16" height="16" opacity="0.5"><foreignObject width="16" height="16"><div xmlns="http://www.w3.org/1999/xhtml">A</div></foreignObject></svg>""",
            // What Illustrator writes: entities for its namespaces, declared in the DOCTYPE.
            "illustrated.svg" to """<!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd" [<!ENTITY ns_svg "$svg">]>""" +
                """<svg xmlns="&ns_svg;" width="16" height="16"><rect width="16" height="16"/></svg>""",
        )
        val kept = setOf("drawn.svg", "illustrated.svg")
        for ((name, text) in icons) write(folder, "a/icons/$name", text)
        File(folder, "a/icons/picture.png").writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()))

        val (folders, messages) = logged { MetamodelFolders.read(listOf(folder)) }
        assertEquals(kept.map { "a/icons/$it" }.toSet() + "a/icons/picture.png", folders.folders.single().images)
        val warned = messages(Level.WARN)
        assertEquals(icons.size - kept.size, warned.size, "$warned")
        for (name in icons.keys - kept) assertTrue(warned.any { "a/icons/$name is left out: " in it }, "$name: $warned")
        assertTrue(warned.any { "a/icons/script.svg is left out: it has a <script> element." in it }, "$warned")
        assertTrue(warned.any { "a/icons/broken.svg is left out: it is not well-formed XML." in it }, "$warned")
        assertTrue(warned.any { "a/icons/subset.svg is left out: it names a style sheet to apply to it." in it }, "$warned")
        assertTrue(warned.any { "a/icons/xslt.svg is left out: it has XSLT in it." in it }, "$warned")
    }

    @Test
    fun `a metamodel kept in one file claims its base, so an image the folder lacks is not asked for`() {
        val folder = File(dir, "one-file")
        write(folder, "a.ttl", prefixes + """
            <https://acme.example/a/metamodel#A> a arch:Metamodel ; skos:prefLabel "A" ;
                arch:modelConcepts <https://acme.example/a/onto#> .
            <https://acme.example/a/onto#> a owl:Ontology .
            <$thing> a owl:Class ; rdfs:subClassOf arch:Element ; skos:prefLabel "Thing" .
        """.trimIndent())
        val folders = MetamodelFolders.read(listOf(folder))
        assertTrue(folders.claims("https://acme.example/a/icons/missing.svg"))
        assertFalse(folders.claims("https://acme.example/b/icons/missing.svg"))
    }

    @Test
    fun `an IRI is the metamodel's own when it is a document of the folder or in a namespace of one`() {
        val folder = File(dir, "own")
        metamodel(folder, "a", "Thing")
        // The manifest does not name the viewpoints, so no metamodel that a model uses has this document.
        write(folder, "a/a-viewpoints.ttl", prefixes + """
            <https://acme.example/a/viewpoints#> a owl:Ontology ; owl:versionIRI <https://acme.example/a/viewpoints/1.0.0#> .
            <https://acme.example/a/viewpoints#Overview> a arch:Viewpoint .
        """.trimIndent())
        // A copy of a published language, which keeps its links.
        write(folder, "copies/onto.ttl", prefixes + """
            <https://meta.linked.archi/archimate4/onto#> a owl:Ontology .
            <https://meta.linked.archi/archimate4/onto#Goal> a owl:Class .
        """.trimIndent())
        val folders = MetamodelFolders.read(listOf(folder))
        for (own in listOf(
            thing, a, "https://acme.example/a/onto#NotDeclared", "https://acme.example/a/viewpoints#Overview",
            "https://acme.example/a/viewpoints#", "https://acme.example/a/viewpoints", "https://acme.example/a/viewpoints/1.0.0#",
        )) assertTrue(folders.describes(own), own)
        for (other in listOf(
            "https://acme.example/", "https://acme.example/a/handbook", "https://acme.example/b/onto#Widget",
            "https://meta.linked.archi/archimate4/onto#Goal", "http://www.w3.org/2004/02/skos/core#prefLabel",
        )) assertFalse(folders.describes(other), other)
        assertFalse(MetamodelFolders.NONE.describes(thing))
    }

    @Test
    fun `an address under a folder's metamodel is matched as a browser and a server read it`() {
        val folder = File(dir, "spelled")
        metamodel(folder, "a", "Thing")
        write(folder, "a/icons/x.svg", """<svg xmlns="http://www.w3.org/2000/svg"/>""")
        // A second x.svg, so that an address is found by its path under the base, not by its file name.
        write(folder, "elsewhere/x.svg", """<svg xmlns="http://www.w3.org/2000/svg"/>""")
        val folders = MetamodelFolders.read(listOf(folder))
        val spellings = listOf(
            "HTTPS://ACME.example/a/icons/", "//acme.example/a/icons/", "https://acme.example/b/../a/icons/",
            "https://acme.example/b/%2e%2E/a/icons/", "https://acme.example/%61/icons/", "https://%61cme.example/a/icons/",
            "https:\\\\acme.example\\a\\icons\\", "https:acme.example/a/icons/", "\\\\acme.example/a/icons/",
            "https://ac\tme.exam\nple/a/icons/", " https://acme.example/a/icons/", "https://acme.example:443/a/icons/",
            "https://acme.example:0443/a/icons/", "https://user:secret@acme.example/a/icons/", "https://acme.example./a/icons/",
            "https://acme.example\u3002/a/icons/", "https://acme.example//a/icons/", "https://acme.example/a//icons/",
        )
        for (spelling in spellings) {
            assertEquals(MetamodelFolders.Image(1, "a/icons/x.svg"), folders.imageFor(spelling + "x.svg"), spelling)
            assertTrue(folders.claims(spelling + "missing.svg"), spelling)
        }
        for (other in listOf("https://acme.example/b/icons/", "https://acme.example/%62/icons/", "https://acme.example:8443/a/icons/",
            "http://acme.example/a/icons/", "https://other.example/a/icons/", "https://acme.example/a%2Ficons/")) {
            assertNull(folders.imageFor(other + "x.svg"), other)
            assertFalse(folders.claims(other + "missing.svg"), other)
        }

        // A host written as an IPv4 address is read as a browser reads one, whatever the numbers are written in.
        val numbered = File(dir, "numbered")
        write(numbered, "m.ttl", prefixes + """
            <http://10.1.2.3/m/metamodel#M> a arch:Metamodel ; skos:prefLabel "M" .
        """.trimIndent())
        val atAddress = MetamodelFolders.read(listOf(numbered))
        for (host in listOf("10.1.2.3", "167838211", "0xa.1.0x203", "012.1.2.3", "10.1.515", "0x000000000a.1.2.3", "0000000000000012.1.2.3")) {
            assertTrue(atAddress.claims("http://$host/m/icons/missing.svg"), host)
        }
        // Another address is not claimed, nor is a host with a sign in a part, which makes it a name.
        for (host in listOf("10.1.2.4", "10.1.2.0x+3", "10.1.2.+3")) {
            assertFalse(atAddress.claims("http://$host/m/icons/missing.svg"), host)
        }

        // An address that is not one a browser asks for, or that the reading cannot take, such as a host with a label
        // too long for IDN.toASCII, does not stop the run, and is tried as written first.
        val tooLong = "https://\u00e9" + "a".repeat(1001) + ".example/x.svg"
        for (odd in listOf("", "http://[::1", "https://ex ample.org/a", "http://exa%zzmple/", "javascript:alert(1)",
            "data:image/svg+xml,<svg/>", "http://example.org:99999/", "http://example.org:+80/", "http://", "https:///", "http://0x/x",
            tooLong, "https://%C3%A9" + "a".repeat(1001) + ".example/x.svg", "https://\u3002/x.svg")) {
            assertEquals(odd, MetamodelFolders.spellings(odd).first(), odd)
            assertFalse(folders.claims(odd), odd)
        }
        assertFalse(MetamodelFolders.NONE.claims(tooLong))
    }

    @Test
    fun `a folder inside another folder given is refused, one beside it is not, and a path in it that is no folder is named so`() {
        val outer = File(dir, "outer")
        metamodel(outer, "a", "Thing")
        val inner = File(outer, "inner").also { metamodel(it, "b", "Widget") }
        for (roots in listOf(listOf(outer, inner), listOf(inner, outer))) {
            val refused = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(roots) }
            assertTrue("${inner.path}: this folder is inside ${outer.path}, which is given too." in refused.message!!, refused.message)
        }
        // Of several, the first folder given that is inside another is named, with the first folder it is inside.
        val innermost = File(inner, "innermost").also { metamodel(it, "d", "Piece") }
        val nested = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(listOf(innermost, inner, outer)) }
        assertTrue("${innermost.path}: this folder is inside ${inner.path}, which is given too." in nested.message!!, nested.message)
        val beside = File(dir, "outer2").also { metamodel(it, "c", "Part") }
        assertEquals(2, MetamodelFolders.read(listOf(outer, beside)).folders.size)
        // A mistyped path, or a file, inside a folder given is reported for what it is.
        val missing = File(outer, "inenr")
        val noFolder = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(listOf(outer, missing)) }
        assertEquals("--metamodels ${missing.path}: there is no such folder", noFolder.message)
        val file = File(outer, "a/a-onto.ttl")
        val aFile = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(listOf(outer, file)) }
        assertEquals("--metamodels ${file.path}: this is a file, not a folder", aFile.message)
    }

    @Test
    fun `a folder given twice is refused, and two folders with one document are named with an IRI as written`() {
        val first = File(dir, "first")
        metamodel(first, "a", "Thing")
        val twice = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(listOf(first, File(first, "."))) }
        assertTrue("this folder is given twice" in twice.message!!, twice.message)

        val second = File(dir, "second")
        metamodel(second, "a", "Thing")
        val both = assertThrows(MetamodelFolders.FolderError::class.java) { MetamodelFolders.read(listOf(first, second)) }
        assertTrue("say they are <https://acme.example/a/metamodel#>." in both.message!!, both.message)
    }

    /** Runs [block] and returns what it returned with the messages it logged, by level. */
    private fun <T> logged(block: () -> T): Pair<T, (Level) -> List<String>> {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        root.addAppender(appender)
        try {
            val result = block()
            val events = appender.list.map { it.level to it.formattedMessage }
            return result to { level -> events.filter { it.first == level }.map { it.second } }
        } finally {
            root.detachAppender(appender)
        }
    }
}
