# Changelog

## Unreleased

- **No IRI of a `--metamodels` folder's metamodel is a link.** A page names a type of such a metamodel without a link,
  because the metamodel may not be published. The viewpoint that a view conforms to was a link all the same when the
  folder had a document of its own for the viewpoints, and on the SPARQL page every IRI of the metamodel was one. Now
  they are shown as text too, with the IRI on hover
  ([A metamodel of your own](docs/01-architecture.md#a-metamodel-of-your-own)).
- **A hidden file in a `--metamodels` folder is left out with a warning.** rdf2docs does not read a file or a folder
  whose name starts with a dot, and neither does la-gram. It said nothing about that, so a metamodel's file could be
  missing from the site for no visible reason. Now it names each hidden RDF document or image, and each hidden folder
  that has one.
- **A run without a network says once that meta.linked.archi cannot be reached.** It said so up to four times, in two
  different messages, because several threads found out at the same time. An address under meta.linked.archi that is
  not a valid URI, for example one with a space, no longer makes the run act as if meta.linked.archi could not be
  reached.
- **`scripts/release.py` keeps the page about the current state up to date.** It sets the version and the release's date
  there, which had to be done by hand, and stops when the page does not say what the new version brings
  ([Making a release](docs/03-devops.md#making-a-release)).

## 0.5.3 — 2027-01-02

- **`--ai-context` and `--html-pages` without a value turn their output on.** Both outputs are made unless an option
  says otherwise. Given without a value, each of the two options turned its own output off, although the documentation
  says that it turns the output on. Now `--ai-context` means the same as `--ai-context=true`. To leave an output out,
  write `--ai-context=false` or `--html-pages=false`, as before
  ([Boolean option behaviour](docs/00-cli.md#boolean-option-behaviour)).
- **A run that is stopped leaves no Chrome behind.** When rdf2docs was stopped with `kill` or `timeout` while la-gram's
  renderer drew the views, the Chrome that it had started ran on, and Chrome's profile stayed in the folder for
  temporary files. The profile also stayed after Ctrl+C, and when Chrome did not start. Now Chrome ends with the run,
  and its profile is deleted. `kill -9` still leaves the two behind, because it gives Java no chance to end Chrome
  ([Drawing the views](docs/01-architecture.md#drawing-the-views)).

## 0.5.2 — 2027-01-02

- **The container image prints no Fontconfig error for a user other than root.** Run as another user, for example
  with `--user "$(id -u):$(id -g)"`, the image printed *Fontconfig error: No writable cache directories* five times
  when the built-in renderer measured a text. The run ended well, and its drawings were the same as root's. The image
  now carries Fontconfig's cache of its fonts, which every user can read
  ([The container image](docs/03-devops.md#the-container-image)).

## 0.5.1 — 2027-01-02

- **The built-in renderer draws a shape's glyph and name as la-gram 0.7.0 draws them.** The built-in renderer draws the
  views with `--renderer built-in`, or where no Chrome or Chromium is found. In the drawings of the seven sample models,
  1,195 of the 1,226 shapes are now drawn as la-gram draws them, where 324 were before:
  - The glyph in a shape's corner is 14 units wide instead of 20, so more of a name fits on a line. In an octagon, such
    as ArchiMate's goal, the glyph no longer lies across the cut corner, and the name keeps clear of it.
  - A name stays inside the slanted or curved sides of a parallelogram, a hexagon and an ellipse.
  - A shape shows as many lines of its name as it holds, where it showed three. A name, a note's text or a line's name
    that is cut short ends in "…".
  - A drawing is made large enough for a name that is drawn under its shape, such as a junction's.

  A name can be a fraction of a unit to the side of where la-gram draws it
  ([la-gram's renderer](docs/04-current-state.md#la-grams-renderer)).
- **The built-in renderer draws an element as its glyph alone as la-gram 0.7.0 draws it.** A view can say that an
  element is drawn as its glyph and not as a box (`arch-vis:IconCentric`):
  - The glyph is stretched over the element's whole box, and its lines keep their width. It was fitted into the box
    above a band for the name.
  - The parts that the glyph encloses, such as an actor's head or a component's body, are filled with the element's
    colour, and shaded where the element has a gradient. They were not filled.
  - The name is under the box. It is over the glyph where the element's own look, or a notation that draws the type as
    its glyph, says a text position.

  The built-in renderer reads the glyph from the files that the jar carries, from a `--metamodels` folder or from
  meta.linked.archi. A glyph at another address is stretched over the box, but not filled
  ([la-gram's renderer](docs/04-current-state.md#la-grams-renderer)).
- **`@linked.archi/diagram-viewport` is released through GitHub Actions.** A tag `diagram-viewport-v<version>` packs
  the package and stages the version on npm with provenance, where a maintainer approves it.
  `scripts/release_diagram_viewport.py` makes the tag
  ([Releasing the viewport package](docs/03-devops.md#releasing-the-viewport-package)). The script stops before any
  change if the GitHub environment `npm` is missing or has no required reviewer, because the job that stages the
  package would then run without a review.

## 0.5.0 — 2027-01-01

- **Annotation layers.** In la-gram, notes, shapes, lines and highlights can be kept in layers over a model's diagrams
  (`arch-vis:Overlay`), for example one layer for each review. A view's page now has a tick box for each layer, which
  shows or hides it in every presentation. Where several layers highlight the same element, it looks as la-gram draws
  it for the layers that are shown. The browser remembers the choice and uses it in the site's other views. A link to an
  annotation shows its layer. *Download SVG* saves the drawing as it is shown. The built-in renderer shows and hides
  notes, shapes and lines, but draws no highlights
  ([Annotation layers](docs/02-output-format.md#annotation-layers)).
- **A view opens without its annotations.** Up to 0.4.3, the notes, shapes and lines of a layer were always drawn, as if
  they were part of the diagram, and highlights were never drawn. With the new option `--show-annotations`, every view
  opens with all its layers shown. `diagram.svg` is the view as its page opens. A layer that is hidden is still in the
  site, with its text: to keep it out, take it out of the model before the site is made.
- **The views look as la-gram draws them now.** The renderer is built on la-gram-canvas 0.7.0 with kernel 0.1.19. In the
  sites of the six sample models of 0.4.3, 58 of the 79 drawings change a little:
  - A line ends at the border of the shapes it joins. If its first or last bend point was inside one of them, the line
    ran on to that point, and its arrowhead could point the wrong way.
  - The icon in a shape's corner is 14 units wide instead of 20, so more of a name fits on a line. In an octagon, such
    as ArchiMate's goal, the icon no longer lies across the cut corner, and the name keeps clear of it.
  - A long name in a hexagon or an ellipse stays inside the outline. It ran over it before.
  - The ends of lines are the symbols that core-vis publishes, not la-gram's own approximation of them.
  - An element that is drawn as its icon alone is filled with its colour, and its icon fills the whole box.
- **A type based on another one** (`arch-vis:basedOn`) has that type's colours, shape and icon with la-gram's renderer
  as well. Up to 0.4.3, only the built-in renderer drew them, and la-gram's drew a white box. A metamodel given with
  `--metamodels` can extend a published language such as ArchiMate in this way.
- **Arrowheads in the built-in renderer point along their lines.** la-gram records where a line starts and ends as well
  as its bends. The built-in renderer took these two points for bends and drew each end twice, at the same place, so the
  arrowhead had no direction and always pointed to the right. It now draws a recorded route as la-gram does.
- **A type without a published icon is shown as its shape.** In lists, headings, the legend, the model tree and the
  graph's filter, such a type had an empty place instead of an icon, for example BPMN's events and most types of a
  metamodel given with `--metamodels`. Its icon is now its shape in its own colours, as in la-gram's palette. It is part
  of the page, so it is shown offline as well. A type that no notation describes still has no icon.
- **The index page shows what is in the folders of a model saved by la-gram.** Each folder said 0, and everything was
  under *Unorganised*, because the page read only the lists that the converters write. It now also reads the elements
  that say which folder they are part of, as the model tree does. The graph's filter by folder follows the same rule. A
  folder that only its parent lists is no longer shown a second time at the top, and two folders that list each other no
  longer stop the run.
- **Santa's Workshop**, one more sample model, in the playground and on the demo site: ArchiMate 4 with a metamodel of its
  own, five views and three annotation layers. A line of `playground/samples.txt` can name the folder of a model's own
  metamodel. `playground/run-sample.sh` downloads the folder and gives it to rdf2docs with `--metamodels`.
- **`@linked.archi/diagram-viewport` 0.2.0**: `showDrawing` takes the area that a drawing covers as a second argument,
  for a drawing of which a part is shown or hidden.

## 0.4.3 — 2026-12-26

- **A model in a ZIP archive is refused.** The run stops with exit code 2 before it writes anything, and the message
  says to unpack the archive. ZIP was never a documented input, but the run did not stop: it wrote a site without
  diagrams, because la-gram's renderer cannot open a ZIP archive. A run with `--renderer built-in`, which did draw
  them, now stops as well. Models compressed with gzip or zstd are read as before.
- **No Java warning for a model compressed with zstd.** Java 25 printed four lines of warning, because zstd-jni, which
  reads the file, loads a native library. The jar's manifest now allows this. A later version of Java will refuse to
  load the library without it.
- **The text of a release on GitHub** is the version's section of the changelog. `scripts/release.py <version> --notes`
  prints it.

## 0.4.2 — 2026-12-25

- **No more links to pages that do not exist.** A resource has no page when its IRI cannot be a folder of the site, for
  example because the IRI ends in `#`. Its name was still a link on the other pages, in the tree, on the graph and RDF
  pages and in SPARQL results, and the link opened nothing. The name is now shown without a link, with the IRI on hover.
  The same goes for a property or a type of the model's own vocabulary whose IRI is under `--base`: the site of the
  ArchiSurance sample had 1,214 such links. The AI context gives no *Data Model* address for a resource without a page.
- **Drawings of a compressed model.** la-gram's renderer drew no views when the model file was compressed with gzip or
  zstd, so the site had no diagrams. The renderer now draws the same views as for the uncompressed file.
  `generate --help` says that the model file may be compressed.
- **The notation pack** is refreshed from Linked.Archi Meta: core 0.9.0 with core-vis 0.13, and the languages' current
  ontologies and notations. The sites of the sample models do not change.
- **A checksum for the jar.** Each release has a file `SHA256SUMS` to check a downloaded jar with
  ([Checking a download](docs/03-devops.md#checking-a-download)).
- **The GitHub Actions template** (`ci/github/rdf2docs.yml`) uses the current major versions of GitHub's actions. On a
  runner of your own, they need version 2.327.1 or later of GitHub's runner. The upload step now sets
  `include-hidden-files`, because the new version of its action otherwise leaves out files and folders whose names start
  with a dot, and a page's folder can have such a name.
- **rdf2docs is built with Gradle 9.9.4, Kotlin 2.4.21 and Shadow 9.6.1.** The versions used before have published
  security advisories. The advisories concern the computer that builds rdf2docs, not the jar. The jar has Kotlin's
  library 2.4.21. The Gradle wrapper now checks Gradle's download against its checksum, and rdf2docs' own workflows name
  each GitHub action by its commit.
- `scripts/release.sh` is removed. `scripts/release.py` makes the releases.

## 0.4.1 — 2026-12-23

- **Libraries with published security advisories are raised to versions with the fixes.** RDF4J 6.0.0 brings in
  versions of Jackson, Apache HttpClient, Guava, zstd-jni and brotli4j that have published advisories, some of them
  critical. rdf2docs now bundles Jackson 3.3.1 (jackson-core and jackson-databind, with jackson-annotations 2.23),
  Apache HttpClient 5.6.4, Guava 33.8.0-jre, zstd-jni 1.6.0-3 and brotli4j 1.24.0; `build.gradle.kts` lists the
  advisories each version fixes. A run uses only two of these libraries: Guava, whose cache RDF4J's memory store
  uses, and zstd-jni, when the input file is compressed with zstd. jsonld-java 0.13.6, which RDF4J also brings in,
  keeps its own copy of an older Guava, and no release of jsonld-java has a newer one. rdf2docs cannot run
  jsonld-java, because jsonld-java needs Jackson 2, which rdf2docs does not bundle. The sites rdf2docs writes do not
  change.

## 0.4.0 — 2026-12-23

- **A metamodel of your own.** `--metamodels <folder>` documents a model on a metamodel rdf2docs does not carry, such
  as one that is not published. rdf2docs reads the folder as la-gram reads one given to *Upload metamodel or asset
  files…*: every Turtle, TriG and N-Triples file and every image in it, a file that describes a model left out; a
  `.jsonld`, `.rdf`, `.owl` or `.nq` file, which la-gram also reads, is left out with a warning, and a document the
  notation pack also carries is read from the folder. The pages, the tree and the graph show the metamodel's type
  names, groups and icons, a view's page offers its presentation contexts, and la-gram's renderer and the built-in
  renderer draw the views in its notation. Its icons are copied into the site, under `_assets/metamodels/`, so no
  page asks for anything from the address the metamodel would be published at, and the resource pages name the
  metamodel's IRIs, such as a type's in its badge, without linking them; a SPARQL result still links them. A folder
  that cannot be used, a folder given twice or inside another folder given, or two folders that hold the same
  document, stop the run with exit code 2 before it writes anything. A symbolic link in a folder, and an SVG that
  could run a script when it is opened by itself, are left out with a warning, and a file's format is told by its
  last extension. Each run copies the images again. A model that declares a metamodel that neither the notation pack
  nor a folder has is warned about: its types are listed under Unclassified in the tree, and the warning names
  `--metamodels`.
- **A descriptor based on another** (`arch-vis:basedOn`, core-vis 0.12) is read as the kernel reads it: a type
  whose descriptor says only what differs from its parent type's is drawn with the parent's look, its own values
  in place. The built-in renderer, the icons and the lists have it; la-gram's renderer has it once it is built on a
  la-gram-canvas release with kernel 0.1.9 or later.
- The CI templates have a variable for the folders, `METAMODELS` on GitHub and `RDF2DOCS_METAMODELS` on GitLab.
- With la-gram's renderer, a picture placed anywhere but Fill (`arch-vis:imagePosition`) is in a view's first drawing
  and in its `diagram.svg` too. la-gram draws such a picture once it has loaded it, so the first drawing that used it
  lacked it; the drawing is now made again once its pictures are loaded.
- A colour given as a `url(…)` of another document, or with a backslash, with which CSS writes `url(` in other ways,
  is not drawn, so a drawing asks nothing of another document's address. core-vis allows neither. The built-in
  renderer takes the notation's colour instead, and la-gram's renderer draws none.
- `generate --help` prints the command's options and exits with 0, and `generate --version` prints the version.
  `generate --help` used to complain of the missing required options and exit with 2.
- *Download SVG* on a view's page gives each shape's link to its page, and each image copied from a `--metamodels`
  folder, its full address, so the saved file still finds them.

## 0.3.0 — 2026-12-08

- The model tree has faster search and filters for types, view membership, and RDF and custom properties.
- The model tree, graph controls, node details, and named-graph panels can be resized, hidden, and restored.
- Resource links and searchable properties start collapsed above diagrams. View headings use the asserted
  `View` label for resources typed as both core `View` and `Diagram`.
- Each resource has a syntax-highlighted Turtle preview with search, copy, and full-screen controls. Select
  or deselect any graph, including Semantic, to search and copy just the selected facts.

## 0.2.0 — 2026-12-06

- `scripts/release.py` previews or publishes a release: it updates the version, changelog and examples, waits
  for CI on the release commit before pushing its tag, and watches the release and demo deployment.
- **la-gram's renderer draws the views.** `@linked.archi/la-gram-canvas` 0.6.0, la-gram's own drawing code, on the
  Linked.Archi kernel 0.1.8, runs in headless Chrome or Chromium while the site is generated, so that a view looks as la-gram draws it: a nested shape
  inside its container and above it, overlapping shapes in their drawing order (`arch-vis:zOrder`, else by IRI),
  every line above every shape. `--renderer la-gram` is the default and `--renderer built-in` the port rdf2docs drew
  with until now; `--chrome`, else `CHROME_PATH`, names the browser. With none found, the run says so and draws with
  the built-in renderer. A view of nodes la-gram does not draw, such as bare `arch-vis:Node`s, has no diagram, its
  shapes listed.
- **Drawn the same without a network.** The kernel's own metamodels and the notation pack hold every language the
  renderer draws; meta.linked.archi is asked only for a language neither has.
- **The container image** has Chromium's headless shell, and fonts with Arial's metrics, on Debian
  (`debian:trixie-slim`) with Eclipse Temurin's Java 25 runtime. It draws as root and as any other user, without a
  network; CI draws a sample model in it both ways.
- **Faster on large models.** Which resources get a page is decided in one pass over the statements, each test a
  set, where a query walked every folder's entries for each subject; the data pages' Turtle blocks share one prefix
  table. The pages are the same.
- **The notation pack** refreshed from linked-archi-meta: core 0.8.0 with core-vis 0.11, the manifests'
  cross-language mappings, ArchiMate 4's relationship multiplicity, the taxonomies' ordered collections.

## 0.1.1 — 2026-12-03

- The static diagram page and the Linked.Archi Workspace share the SVG viewport for pan, zoom, Fit, actual size
  and keyboard navigation. Generated pages load the script from disk with their other assets.
- **`scripts/release.sh <version>`** makes a release: it dates `## Unreleased`, sets the version in
  `gradle.properties` and names it in the docs and the CI templates, builds and tests at it, and commits and tags
  it; with `--push`, it pushes `main`, waits for CI to pass on it and pushes the tag. `--dry-run` shows what it
  would change.
- **Two more sample models**, case studies that join several languages in one graph: ArchiSurance and VIO Group.
  `playground/samples.txt` lists the samples, for `playground/run-sample.sh` and the demo site.
- **The demo site's index** (`playground/demo-site.sh`) shows each sample as a card: its languages, what it was
  made from, its counts of elements, relationships and views, its base IRI and licence, and links to its
  documentation, its AI context and the model.

## 0.1.0 — 2026-11-25

### Added: releases, a container image and CI templates

- **Licence.** Apache License 2.0 (`LICENSE`); `NOTICE` lists what the jar and the sites carry: D3, Cytoscape.js,
  Oxigraph, and the Linked.Archi notation under CC BY 4.0.
- **The container image** `ghcr.io/linked-archi/rdf2docs`: Java 25's runtime and the jar, run as `rdf2docs`, for
  `linux/amd64` and `linux/arm64`, with no entrypoint of its own so that a CI job's script runs in it.
  `RDF2DOCS_JAVA_OPTS` passes options to the JVM.
- **GitHub Actions** (`.github/workflows/`): `ci.yml` tests and builds every push and pull request, image included;
  `release.yml`, on a tag `v<version>`, builds the jar at that version, attaches it to a GitHub release, pushes
  the image tagged with the version, its minor version and `latest`, and publishes the demo site (`demo.yml`), the
  documentation of every sample model on GitHub Pages.
- **CI templates** (`ci/`): a GitHub Actions workflow and a GitLab CI job that publish the documentation of a model
  kept in a repository on GitHub or GitLab Pages at every push, with its AI context beside it.
- **`--version`** prints the version the build wrote into the jar's manifest, `gradle.properties`' `version` or
  the release tag's.
- **The sample models** are [linked-archi/sample-models](https://github.com/linked-archi/sample-models)' — an
  ArchiMate 4 shop drawn in la-gram, an ArchiMate 3.2 payment platform, a BPMN order domain and a UML shop.
  `playground/run-sample.sh` documents them, downloading each on first use (or reading a local checkout,
  `SAMPLE_MODELS`); it replaces the three scripts that read models from other repositories' working trees.

### Changed: a type's icon is what meta.linked.archi publishes

- **As published.** A type's icon in the tree, the lists, the legends and the details was its glyph on a tile drawn
  in the type's colours. It is now what meta.linked.archi publishes for the type, unchanged: its picture
  (`arch:prefVisNotation`), the whole figure, drawn 32 × 16; else its glyph (`arch-vis:iconSymbol`) alone; else
  none, an empty place so that names line up. A view keeps the tree's mark, ▦.
- **A relationship is its whole line.** A relationship type without a picture — ArchiMate's and BPMN's have none — is drawn from
  its notation: a short diagonal in its line style and colour with both ends' decorations, a 24 × 24 SVG inline as a
  `data:` URI. *Serving* is a line with an open arrowhead, *Aggregation* one with a hollow diamond at its source,
  *Realization* a dotted one with a hollow arrowhead, *Association* a plain line.
- **What is not served is not shown.** A run asks meta.linked.archi once for each picture and glyph (a `HEAD`
  request) and passes over one it answers 404 for — ArchiMate 3.2's relationship pictures, under
  `https://meta.linked.archi/archimate/v3/img/` — for the next choice, in the icons and in the diagrams' badges.
  When meta.linked.archi cannot be reached, they are linked unchecked.
- **The notation pack is refreshed** from linked-archi-meta, whose ArchiMate 3.x ontologies no longer name
  unpublished pictures: an element type's is the one under `archimate3/icons/` its notation gives, and a
  relationship type has none, so it is drawn as its line, as ArchiMate 4's is.

*NotationTest*.

### Fixed: the graph showed one node

- **Relationships by their ends.** The graph's edges, an element's *Relationships* tab, a relationship's *Endpoints*
  tab and the SPARQL examples asked for `arch:QualifiedRelationship` and `arch:Element`, which la-gram does not state:
  it states the language's type alone (`am4:Serving`). A model saved from la-gram had no edges, so a node stood
  alone. A relationship is now whatever has an `arch:source` and an `arch:target`, as its page is classified.
- **The graph config hides element types only.** `excludedNodeTypes` was read for relationship types too, which in
  the graph are edges: the playground's config, listing ArchiMate's relationship types, hid every edge of
  ArchiSurance. Every relationship type now starts shown; the playground's config hides *Grouping* and *Location*.
  What a reader's browser remembered under the old rule is not carried over.
- **A view in the middle.** With views not shown as nodes, a view in the middle stood alone; it now stands for
  what it shows — its elements and the relationships between them. The option reads *Show views, linked to their
  elements*, and view types are a group of their own in the type filter. When there is next to nothing to draw, a
  note says why and offers what would show more.

*NotationTest*.

### Added: the model tree, the header's menus, the notation's icons from meta.linked.archi, zoom and pan

- **The model tree** is on the left of the index and of every resource's page, built as la-gram's Model Explorer
  builds it: the model, then *Views*, *Elements* and *Relationships* by type, and *Unclassified*; with the model's
  own folders (*Folders* | *Types*), each group's folders first, folded, a folder under the groups of what it
  holds. It filters by name or type; a row opens its page; the page's own row is selected and unfolded to, and on a
  view's page the concepts it draws are marked. The grouping and what is folded are kept from page to page.
  `_assets/data/tree.js` and `_assets/js/tree.js`.
- **The header** has what the index's left menu had: *Models* and *Folders* menus, on every page; a folder opens its
  section of the index. The index's sidebar is gone.
- **The notation's icons are meta.linked.archi's.** A glyph, a type's picture and a decoration's symbol are shown at
  their IRIs, where meta.linked.archi publishes them. The notation pack holds the languages' Turtle files only, and
  no icon is copied into the site or drawn by rdf2docs: `_assets/notation/`, `_assets/types/` and `_assets/figures/`
  are gone. Cytoscape draws a node as its type's published picture, else its shape with its glyph as a badge. The
  lines' end decorations are read from their published symbols when a view is drawn, and drawn from their built-in
  geometry without a network.
- **The diagram zooms and pans**: the wheel or a pinch zooms at the pointer, dragging anywhere pans and opens
  nothing, a double-click zooms in; `+`, `−`, `0`, `1` and the arrows; *Fit*, *1:1* and full screen. The zoom is the
  drawing's `viewBox`, so it stays sharp; a page opened at a shape is zoomed to it.

*NotationTest*.

### Added: diagrams in their notation, the graph in two renderers, SPARQL and the model as RDF

The diagrams were grey boxes joined by grey arrows: every element the same rectangle, every relationship the
same arrowhead, whatever its language. The graph page had one renderer and three controls, and the model's own
data could be read only a resource at a time, in its `facts.ttl`.

- **The notation.** A view is drawn in its language's visual notation: each element in its notation's shape, fill,
  line and glyph, as a box with a badge, as its glyph or as its shape, its name laid out clear of the badge, in a
  container at its top; each line in its notation's line style and end decorations, drawn from core-vis's
  published symbols, docked on the outline drawn, above every shape; groups, notes, shapes and references as
  figures. A node's or a line's own look in the view is drawn over the notation's. The lookup, the geometry and
  the drawing are ported from the notation layer la-gram draws with (`notation/`), and the languages are a
  notation pack in the jar, refreshed from linked-archi-meta by `scripts/sync-notation.sh`: ArchiMate 3.2 and 4,
  BPMN, BPMN Lite, C4, UML, LeanIX, Backstage and Basic, loaded as the model's IRIs need them.
- **Presentation contexts.** A view's page switches between its languages' contexts: the notation set each uses,
  and the names, pictures, label expressions and looks the model gives each audience. `--presentation-context`
  chooses the one a page opens with; only that drawing carries the shapes' fragments as ids.
- **The diagram** zooms, fits and pans, shows the names on its lines, points out the shapes of a type from its
  legend, and downloads as SVG; a shape opens its concept's page.
- **Icons and groups.** Each concept is shown with its type's icon, its type
  and its group in its language's taxonomy (a layer, a domain, a relationship category). The index lists by folder
  or by type, every folder, group and type a collapsible section with its count; every list sorts and filters; type
  chips show or hide an element type. The details table names each predicate in words, a type by its icon and
  name, a concept by its icon and name, a shape by what it draws, a folder by its name. A relationship with no name
  is named by its ends, `Customer → Place order`.
- **The graph** is drawn by D3, its link distance and strength, repulsion, collision, gravity and friction on
  sliders, or by Cytoscape.js, each node its type's figure and each edge in its notation, laid out as a force,
  rings, a tree, a circle or a grid. Both filter by element type, relationship type and model, show a node's
  neighbourhood to a depth or the whole graph, find a node, centre on one from the folder tree, and show what is
  selected. The graph config's `filterGroups` group the type filter when it gives any.
- **SPARQL** (`sparql.html`): Oxigraph, in the page, over every named graph; example queries, recent queries, the
  results linked to the pages of what they name and downloaded as CSV, TSV, JSON or Turtle.
- **RDF** (`rdf.html`): the model as TriG, a section per named graph, chosen by graph, searched as text or as a
  regular expression, and downloaded; `model.trig`, the whole graph.
- **From disk.** D3, Cytoscape.js and Oxigraph are carried in `_assets/vendor/`, Oxigraph as a classic script with
  its WebAssembly inlined, and the pages' data are scripts: every page works opened from disk as well as served.
  `graph-nodes.json`, `graph-edges.json`, `graph-folders.json` and `graph-filters.json` are replaced by
  `_assets/data/graph.js`.

*NotationTest*; *StaticPublishingTest*, whose bend point test reads the line's points and checks its ends docked
on the shapes.

### Changed: pages follow the IRI layout of DD-41

The converters now write no blank nodes and name a view's shapes in the view's IRI, `{view}#node-{id}`
(DD-41, and the converters' changelog). rdf2docs gave a page to every IRI subject under `--base` except six
excluded types, so each part and route cell became a page of its own. On the converters' current output it
wrote 53 pages for `payment-platform.xml` and 671 for ArchiSurance, where it had written 29 and 325 before
the converters named their parts, and a directory named `view/{v}#link-{id}-points-0` for each of
ArchiSurance's 42 route cells.

- **Pages are chosen by type.** A page is for a view, a relationship, an element (any core class, or a member
  of a model by `arch:inModel` or by a folder), a model, a documentation section (the object of
  `schema:subjectOf`), a provenance record (a PROV class: the run, the converter, the source file, the named
  graphs) and a former name (`dcterms:isReplacedBy`), so that a model IRI from before DD-41 still opens a
  page, which says what replaced it; with `--model-id` that IRI is the base itself, the index's URL, and gets
  no page of its own. Nothing else gets one. Measured on the converters' playground:
  `payment-platform.xml` 30 pages and ArchiSurance 326, the 29 and 325 above plus the former name's page;
  every one of ArchiSurance's 122 elements, 178 relationships and 17 views has a page, and none of its 237
  nodes and 199 connections does.
- **A shape is a fragment of its view's page.** The diagram is in the page as inline SVG, not an `<img>`, and
  each shape has its fragment as `id`: `node-{id}`, `link-{id}`, `link-{id}-point-{i}`. `{view}#node-{id}`
  opens the page at the shape, and a `:target` style marks it. A view with no layout to draw (PlantUML,
  Structurizr) lists its shapes in a table whose rows have the same ids. `diagram.svg` is still written.
- **A link to a shape is its view's page and the fragment**, `view/{v}/index.html#node-{id}`. An element's
  *Views* tab links to the shape that shows it. No directory name holds a `#`.
- **A part is shown on its owner's page.** A property pair with an IRI is on the *Properties* tab again (it
  was read only as a blank node, so `id-ba-merchant`'s `leanixUrl` and `costCenter` were shown nowhere).
  Another part, such as a LeanIX tag or a decision's rationale, is drawn inline as the table of its own
  statements. An IRI under the base that nothing shows is written out rather than linked to a page that does
  not exist.
- **`facts.ttl` holds what its page shows**: the resource's statements, those of its parts and, for a view,
  those of its shapes, each triple once even when a TriG input states it in several graphs. It said "direct
  triples plus a 1-hop neighbourhood" here, which it had not been for some time.
- **A *Provenance* tab** on the page of a view, relationship, element, model or documentation section: the
  source file, the run and the converter that made it, read from the resource itself, else from the named
  graph that types it, else from its model. A provenance record's page has a *Referenced by* tab instead, so
  a run lists what it generated.
- **The AI context is partitioned by model, read from the triples**: `arch:inModel`, else the model whose
  `vann:preferredNamespaceUri` the IRI is in. It dropped the last two segments of the path, which put a
  Backstage element (`element/component/default/payment-api`) in a partition of its own: a graph merged from
  five converted models gave 47 partitions, and now gives 5. Each partition starts with its model and ends
  with the model's documentation sections, quoted; provenance records and former names are not in it.
- The index lists models, documentation sections and provenance records in sections of their own instead of
  under *Unorganised*, and does not list former names. The graph view shows views, elements and
  relationships only.
- A view's own tabs are *Elements in view* and *Relationships in view*, so that a BPMN process that is its
  view has no two tabs called *Relationships*.

### Fixed

- **A folder placed in its parent by `dcterms:isPartOf` alone is in the folder tree.** The converters' standard
  *Elements*, *Relationships* and *Views* folders are placed that way, so every member of a BPMN, LeanIX,
  Backstage, PlantUML or Structurizr model was listed under *Unorganised*.
- **Bend points are drawn in the order of their list.** They were read with an `rdf:rest*/rdf:first` path,
  which returns a list's members in no particular order.
- A node is drawn once even when its element has two labels or its style two values; it was drawn once per
  row of the query.
- Coordinates are read whatever their datatype: the converters write `xsd:double`.
- **The directory of a page is the decoded IRI path**, `element/a b` for `element/a%20b`, since a web server
  and a browser reading `file:` URLs decode a path before they look for the file. Links keep the IRI's form.
- A resource whose IRI cannot be a directory of its own is listed under *Skipped resources* with the reason
  instead of being written somewhere else: the base IRI itself, whose page is the index; an IRI with a
  fragment; a path with an empty, `.` or `..` segment, escaped or not, which would have been written outside
  the output directory; a segment that decodes to `/`.
- A resource with no `skos:prefLabel` is named by its `schema:name`, `rdfs:label` or `dcterms:title`, and a
  model with none of these by the namespace it states. Every DD-41 model IRI ends in `/model`.
- `generation-stats.md` lists the pages written by kind.

### Playground and examples

- `playground/run-archimate-model.sh` and `run-bpmn-model.sh` document the converters' own playground models,
  ArchiSurance and a BPMN model of two processes. They run from any directory and write to
  `playground/out/archisurance` and `playground/out/order-domain`.
- `playground/config/graph-config.yml` groups and hides ArchiMate 3.2's published types.
- The examples in the README and `docs/` use `example.org` IRIs and the jar's real name,
  `rdf2docs-0.1.0-all.jar`. `docs/00-cli.md` lists `--model-id` and `--graph-config`.

### Other changes

- **A single unwritable resource no longer aborts the run.** `HtmlPageGenerator` derives an output
  directory per resource by stripping `--base` from the IRI, so an IRI path segment longer than the
  filesystem allows for one directory name (255 bytes) threw `FileNotFoundException`. Because the
  coroutines shared the caller's `SailRepository` connection, the first failure closed that connection
  and every job still in flight failed with "Connection has been closed"; the process exited 1 with a
  partially written output directory that looked plausible. Each batch now opens its own connection —
  an RDF4J connection is not thread-safe either — and each resource is written independently. Resources
  that cannot be written are counted, logged, and listed with their reason under *Skipped resources* in
  `generation-stats.md`. Pages are not hashed or truncated to fit: the URL of a page is the IRI of the
  resource, and that is the property the output exists to have.
- `HtmlPageGenerator`: `labelCache` is a `ConcurrentHashMap`. It was a plain map read and written from
  every generation coroutine.
- **`ai-context.md` is partitioned, one document per model, indexed from `ai-context.md`.** Generated
  from a merged multi-notation graph it was a single 9.8 MB / 163,797-line file — far past any model's
  context window, so it could not be used for the purpose its own header describes. A single-model
  graph is still written as one file with no index, so single-model runs are unchanged.
- `AiContextGenerator`: sections are ordered views, elements, relationships. Relationships were
  interleaved with elements in one alphabetical run of type headings, which put thousands of entries
  with opaque synthesised ids ahead of the content a reader wants first.
- `AiContextGenerator`: a relationship with no `skos:prefLabel` is headed by its endpoints
  (`Customer → Web Shop`) rather than by the last segment of its synthesised IRI.
- `HtmlPageGenerator`: type headings and type tags show the specific type. Generic core types
  (`arch:Element`, `arch:ModelConcept`, `arch:QualifiedRelationship`) were added to a resource's type
  set as they arrived, so whichever came first stayed at the head of the set and every heading derived
  from it read "ModelConcept" instead of "Class". They are now used only when nothing more specific
  exists.
- `generation-stats.md` reports relationships separately from elements, lists the AI context
  partitions, and lists skipped resources.
- **Aligned on RDF4J 6.0.0**, the version the converters publish with; this tool was pinned to 5.1.0.
  It reads the graphs they write, so a graph they can legitimately emit — RDF 1.2 triple terms and
  base-direction literals, added in 6.0.0 — was a graph this tool could not parse. Requires JDK 25 as
  a consequence, which RDF4J 6.x is compiled for. Also bumps Kotlin to 2.3.0, Gradle to 9.6.1 and the
  Shadow plugin to `com.gradleup.shadow` 9.3.1, matching the converters.
- **Fat jar registers its Rio parser and writer factories explicitly.** RDF4J declares them through
  JPMS `module-info`, which shading discards, so `ServiceLoader` found only whichever legacy service
  file survived the merge: every `facts.ttl` write failed with `UnsupportedRDFormatException: Did not
  recognise RDF format object Turtle`, and a `.ttl` input would not have parsed at all.
  `mergeServiceFiles()` cannot repair that on its own. `META-INF/services` files are now authored in
  `src/main/resources`, as the converters' `core` module does.
- `.gitignore`: ignore `bin/` — the byte-identical copy of `src/` that the Eclipse JDT language server
  writes and that was sitting untracked in the repo — and `out/`.
- `HtmlPageGenerator`: switched from flat `<path>.html` files to per-resource directories (`<path>/index.html` + `facts.ttl`).
- `HtmlPageGenerator`: `facts.ttl` sidecar contains direct triples + 1-hop neighbourhood for each resource.
- `HtmlPageGenerator`: index page now groups resources by RDF type with counts, live search box, and type dropdown filter.
- `HtmlPageGenerator`: resource pages show contextual sections — *Used in views* (via `archvis:archElement`), *Relationships* (for elements: all connected `arch:Relationship` instances with direction and other endpoint), *Connects* (for relationships: source and target elements).
- `HtmlPageGenerator`: all relative links depth-aware (correct `../` prefix based on directory depth).
- `playground/run.sh`: added `rm -rf` cleanup before regenerating output.

### Initial implementation

- AI context Markdown generator and static HTML page generator from RDF (Turtle/TriG).
