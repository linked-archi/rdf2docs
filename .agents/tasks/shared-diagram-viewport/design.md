# Shared diagram viewport

The viewport accepts a host element and its SVG drawings. It controls the SVG viewBox, reports the zoom level
and cleans up its event listeners and resize observer on disposal. Each host supplies its own toolbar and styles.
rdf2docs keeps presentation choices, navigation to shape anchors, downloads and links to concept pages in the
generated site. Gradle puts the same viewport script in the jar and in the npm staging directory. Generated
pages load it as a classic script. The workspace loads the staged package through its build.

## Option for publishing diagrams with la-gram's renderer

An optional publication step could render each saved view and its presentation variants with la-gram's renderer
and the model's pinned kernel and metamodel assets. The current hosted renderer uses a browser DOM. A build-time
adapter could supply the SVG and node/link identities to rdf2docs for its relative concept links, stable shape
anchors, presentation selection and standalone `diagram.svg`. The output remains static and opens from disk.
Evaluate the publishing dependency and cost on real models before choosing the adapter. Use overlapping shapes
with saved drawing order and a Studio-authored style to compare all three tools. Qualify multiple contexts,
converter fixtures and deep links before replacing the Kotlin renderer.
