plugins {
    kotlin("jvm") version "2.4.21"
    application
    id("com.gradleup.shadow") version "9.6.1"
}

group = "archi.linked"
// The version is in gradle.properties; a release sets it from its tag: ./gradlew -Pversion=0.2.0 shadowJar

repositories {
    mavenCentral()
}

dependencies {
    // RDF4J via the BOM, at the version the converters publish with.
    //
    // The generator reads what the converters write, so the two have to agree on what a graph is.
    // While this was pinned to 5.1.0 and the converters were on 6.0.0, RDF 1.2 — triple terms and
    // base-direction literals, added in 6.0.0 — was a graph a converter could legitimately emit and
    // this tool could not parse. Nothing emits RDF 1.2 yet, which is the only reason the split had
    // not been noticed, and the reason to close it now rather than after something does.
    //
    // Version lives in gradle.properties so there is one place to change it, as in the converters.
    implementation(platform("org.eclipse.rdf4j:rdf4j-bom:${property("rdf4jVersion")}"))
    implementation("org.eclipse.rdf4j:rdf4j-rio-turtle")
    implementation("org.eclipse.rdf4j:rdf4j-rio-trig")
    implementation("org.eclipse.rdf4j:rdf4j-model")
    implementation("org.eclipse.rdf4j:rdf4j-query")
    // ValueComparator: the subject scan orders values as SPARQL's ORDER BY did (HtmlPageGenerator.QUERY_ORDER).
    implementation("org.eclipse.rdf4j:rdf4j-queryalgebra-evaluation")
    implementation("org.eclipse.rdf4j:rdf4j-repository-sail")
    implementation("org.eclipse.rdf4j:rdf4j-sail-memory")
    implementation("info.picocli:picocli:4.7.7")
    implementation("org.slf4j:slf4j-api:2.0.16")
    implementation("ch.qos.logback:logback-classic:1.5.16")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")
    implementation("org.yaml:snakeyaml:2.5")

    // The RDF4J BOM sets Jackson, Apache HttpClient, Guava, zstd-jni and brotli4j to versions with published
    // security advisories. The constraints below, and the brotli4j BOM after them, raise these libraries to
    // versions with the fixes. Each because() lists the advisories that the new version fixes.
    // Gradle takes the higher version because the RDF4J BOM is imported with platform(), not enforcedPlatform().
    // Remove a library's line once the RDF4J BOM sets that library to the same version or a later one.
    constraints {
        implementation("tools.jackson.core:jackson-core:3.3.1") {
            because(
                "GHSA-p6pp-m3f8-5c89, GHSA-7hhh-6rmp-j9qf, GHSA-649p-m576-vr99, GHSA-vvjm-vc27-799r, " +
                    "GHSA-qfgh-52x5-cx93"
            )
        }
        implementation("tools.jackson.core:jackson-databind:3.3.1") {
            because(
                "GHSA-5gvw-p9qm-jgwh, GHSA-vvgp-rfg2-7rr6, GHSA-wjgm-6hv5-3cvf, GHSA-q4xh-88c3-wmh7, " +
                    "GHSA-gx83-3vf8-gh7j, GHSA-wv8q-qhhj-9h54, GHSA-cxp5-3px4-pw24, GHSA-m8xf-2cr7-77ph, " +
                    "GHSA-6rrf-47c2-6jh9, GHSA-wvjw-39xc-4jxc"
            )
        }
        implementation("org.apache.httpcomponents.client5:httpclient5:5.6.4") {
            because("GHSA-72q8-9rgw-5g6j, GHSA-hjcp-jmpx-g3qm")
        }
        implementation("com.google.guava:guava:33.8.0-jre") {
            because("GHSA-xxph-c9ww-hj94, GHSA-v5x9-67m3-7m56")
        }
        implementation("com.github.luben:zstd-jni:1.6.0-3") {
            because(
                "GHSA-6mmm-m5x8-3f7x, GHSA-gr85-4c6v-vhc8, GHSA-j5r9-m7fw-rc62, GHSA-v978-3rf5-3qqw, " +
                    "GHSA-pr6c-c2f2-pxrx, GHSA-grxr-jpr2-94j9, GHSA-85xc-g9hc-ph9j, GHSA-vmf7-8r55-92mq, " +
                    "GHSA-cxw8-j6xv-42hc, GHSA-825q-6m8w-vrfg, GHSA-c62c-wjcx-gjxx, GHSA-fh94-9rh7-3mwc, " +
                    "GHSA-779h-x4xj-2f4f, GHSA-8hfr-vm4w-9gfg, GHSA-h5m7-4hv9-cvp3, GHSA-5p5w-hg9r-gx2p, " +
                    "GHSA-8w96-r9r5-4j3r"
            )
        }
    }
    // brotli4j and its native modules move together through their BOM.
    implementation(platform("com.aayushatharva.brotli4j:brotli4j-bom:1.24.0") {
        because("GHSA-x524-jrqf-vwq6")
    })
    
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

val diagramViewportPackage = layout.projectDirectory.dir("packages/diagram-viewport")

tasks.processResources {
    from(diagramViewportPackage.file("diagram-viewport.js")) {
        into("site/js")
    }
}

// The package has a NOTICE of its own: the repository's describes the jar, whose third-party code it does not carry.
tasks.register<Sync>("stageDiagramViewport") {
    from(diagramViewportPackage)
    from("LICENSE")
    into(layout.buildDirectory.dir("diagram-viewport"))
}

kotlin {
    // RDF4J 6.x is compiled for Java 25, so this is set by the dependency rather than by choice.
    // Gradle resolves the toolchain from the JDKs installed on the machine; see gradle.properties
    // if it cannot find one you know is there.
    jvmToolchain(25)
}

application {
    mainClass.set("archi.linked.rdf2docs.MainKt")
}

tasks.shadowJar {
    archiveBaseName.set("rdf2docs")
    archiveClassifier.set("all")
    // RDF4J finds its parsers and writers through service files, so the libraries' service files are merged. Shadow
    // merges Kotlin's module files as well. Shadow can only merge the copies that it is given, and it warns about each
    // of these files unless duplicates are included.
    mergeServiceFiles()
    filesMatching(listOf("META-INF/services/**", "META-INF/*.kotlin_module")) {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    manifest {
        attributes(
            // What `rdf2docs --version` prints.
            "Implementation-Title" to "rdf2docs",
            "Implementation-Version" to project.version.toString(),
            // Lets zstd-jni load its native library, which reads a model compressed with zstd. Without this line, Java
            // prints a warning, and a later version of Java will refuse to load the library.
            "Enable-Native-Access" to "ALL-UNNAMED",
        )
    }
}
