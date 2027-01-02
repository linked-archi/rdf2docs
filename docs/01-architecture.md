# Architecture and flow

## Components

```mermaid
flowchart LR
    A[(RDF file\nTurtle / TriG)] -->|RDF4J Rio| B[GenerateCommand]
    B --> C[SailRepository\nin-memory]
    C --> D[AiContextGenerator]
    C --> E[HtmlPageGenerator]
    N[(Notation pack\nresources/notation)] --> S[NotationSupport\npack, styles, renderer, type looks]
    MF[(Metamodel folders\n--metamodels)] -->|MetamodelFolders| S
    C --> S
    S --> E
    LP[(la-gram's renderer\nresources/lagram)] --> L[LaGramRenderer\nheadless Chrome]
    N --> L
    MF --> L
    A --> L
    L -->|drawings| E
    E --> GP[GraphPageGenerator]
    E --> DP[DataPagesGenerator]
    D --> F[ai-context.md]
    E --> G[html/index.html\nhtml/*.html]
    GP --> GH[graph.html\n_assets/data/graph.js]
    DP --> DH[sparql.html, rdf.html\nmodel.trig, _assets/data/model.js]
```

## Conversion sequence

```mermaid
sequenceDiagram
    participant User
    participant CLI as rdf2docs CLI
    participant Repo as SailRepository (RDF4J)
    participant AI as AiContextGenerator
    participant HTML as HtmlPageGenerator
    participant LG as LaGramRenderer

    User->>CLI: generate --input model.ttl --output-dir out --base ...
    CLI->>CLI: find Chrome or Chromium (--renderer la-gram, the default)
    CLI->>Repo: load RDF (format inferred from extension)
    CLI->>AI: generate(repo, baseIri, ai-context.md)
    AI-->>CLI: Markdown written
    CLI->>HTML: generate(repo, baseIri, html/, drawer)
    HTML->>LG: draw(views with a layout, presentation contexts)
    LG-->>HTML: each view's drawing for each context
    HTML-->>CLI: HTML pages written
    CLI-->>User: exit 0
```

## What each generator queries

Both generators start from the same subject scan, `HtmlPageGenerator.querySubjects`: every IRI subject
under `--base`, with its types, its label and the few statements that decide what it is (an `arch:source`,
an `arch:inModel`, a folder listing it, a `schema:subjectOf` pointing at it, a `dcterms:isReplacedBy`). It reads
the repository statement by statement, each of those tests a set built once, and orders the subjects by IRI as a
SPARQL `ORDER BY` would. It was one query with a test per subject, and the test for a folder listing the subject
walked every folder's entries for each subject: most of a run, on a large model.
Each subject is then a view, relationship, element, model, documentation section, provenance record or
former name, or gets no page at all; the rules are in
[Which resources get a page](02-output-format.md#which-resources-get-a-page).

### AiContextGenerator

Writes the views, elements, relationships, models and documentation sections, one document per model:

1. **Models**: each `arch:Model` and the namespace it states (`vann:preferredNamespaceUri`), and each
   resource's `arch:inModel`. A resource is in its model's document; one with no `arch:inModel` is in the
   document of the model whose namespace its IRI is in.
2. **Per resource**: its literal properties and `schema:additionalProperty` pairs as metadata, and its
   IRI-valued statements as relationships.
3. **Elements in view**: for each view, `archvis:view` → `archvis:archElement`.
4. **Documentation**: for each section, what it documents (`schema:subjectOf`) and its `schema:text`.

### HtmlPageGenerator

Writes a directory per page, then the index:

- **Owners of parts**: every subject that gets no page is matched to the closest page its IRI extends,
  `{owner}/{part}` or `{view}#{shape}` (DD-41's owner rule). That page shows it, and its `facts.ttl`
  holds its statements.
- **Per-resource directory** (`<path>/`):
  - `index.html` — the Details table, with parts drawn inline, and the sections that apply (see
    [Resource page sections](02-output-format.md#resource-page-sections))
  - `facts.ttl` — the resource's statements, its parts' and, for a view, its shapes', as Turtle 1.2
  - `diagram.svg` — for a view with geometry: the drawing as the page shows it when it opens. The drawing inline in
    `index.html` also holds the annotation layers that are hidden then
- **Provenance**: for each page, the PROV statements on the resource, else on the named graph that types
  it, else on its model.
- **Index**: the `arch:Folder` tree, then models, documentation, the remaining views, elements and
  relationships, and provenance records; and the same concepts by type, in their languages' groups.
  `graph.html` shows views, elements and relationships.
- **Layout** (`PageLayout`): every page's header — Index, Graph, SPARQL, RDF, and the *Models* and *Folders*
  menus — and, on the index and the resources' pages, the model tree's panel on the left.

The generated diagram page loads the SVG viewport from `packages/diagram-viewport/`. The same script supplies
pan, zoom, Fit and keyboard navigation to the workspace. The site's `diagram.js` handles presentation selection,
annotation layers, shape anchors, legend and download.

### TreeDataGenerator

Writes `_assets/data/tree.js`, what the model tree is built from, as la-gram's Model Explorer builds it from a
model's contents: for each model, its views (with their kind), its elements, its relationships (named by their ends
when they have no name), the concepts of types no loaded language defines (*Unclassified*), and its folders with
their parents and what each holds; and each type's name and icon. A concept is in the model it states with
`arch:inModel`, else in the model whose namespace its IRI is in. `_assets/js/tree.js` lays the tree out as
la-gram's `model-explorer.ts` and the kernel's `folders.ts` do — Views, Elements and Relationships by type, or each
group with the model's own folders first, a converter's folder for the model itself shown as the model — and fills
the header's menus.

### GraphPageGenerator

Writes `graph.html` and its data, `_assets/data/graph.js`: the elements and views as nodes, each with its type's
look (its icon, its glyph and picture, its shape and colours, its group); the relationships, and the views' membership, as edges, each
relationship with its notation's line style and end decorations; the types, the models and the folder tree for
the filters. The page's script, `_assets/js/graph.js`, draws it with D3 or with Cytoscape.js.

### DataPagesGenerator

Writes `model.trig`, the whole graph, and `_assets/data/model.js`: the prefixes, and each named graph's statements
by subject, a Turtle block each, written with the prefixes known once rather than declared again for each block; where each page is, its name and its icon; and example queries. `sparql.html`
loads the blocks into Oxigraph as TriG; `rdf.html` shows and filters them.

## Drawing the views

A view with a layout is drawn by la-gram's renderer, `@linked.archi/la-gram-canvas`: la-gram's own drawing code,
published as a package, so that a view documented here looks as la-gram draws it. It runs in headless Chrome or
Chromium, started by `LaGramRenderer` for the run.

```mermaid
sequenceDiagram
    participant HTML as HtmlPageGenerator
    participant LG as LaGramRenderer
    participant Page as renderer page in Chrome

    HTML->>LG: draw(views with a layout and their annotation layers, presentation contexts)
    LG->>LG: serve the page, the model and the notation pack on 127.0.0.1
    LG->>Page: open it in headless Chrome
    Page->>LG: GET job.json, the model, the pack's files
    Page->>Page: the model in the kernel's store, its metamodels, a palette per context
    loop every view, for every context
        Page->>Page: renderCompleteDiagramPreview, once for each set of annotation layers needed
        Page->>Page: merge the drawings of a view with annotation layers into one
        opt first context of a view with annotation layers
            Page->>LG: POST /opened (the view as its page opens, an SVG)
        end
        Page->>LG: POST /drawing (the shapes and lines drawn, the SVG)
    end
    Page->>LG: POST /done (what went wrong, if anything)
    LG-->>HTML: each view's drawings
```

1. **What is drawn.** Before writing a page, `HtmlPageGenerator` gives `LaGramRenderer` every view that has a
   layout, with its annotation layers and which of them are shown at first, and the presentation contexts to draw each
   view for: the context the pages open with, then the language's own notation and each other context the notation pack
   names.
2. **The page.** `LaGramRenderer` serves, on 127.0.0.1 at a free port, the renderer page the jar carries
   (`src/main/resources/lagram/`), the model file, the notation pack's files for the languages the kernel does not
   bundle, and the files of the `--metamodels` folders, each folder under `metamodels/<n>/`. It opens the page in
   headless Chrome, with a profile of its own. When the drawings are in, it ends Chrome, deletes the profile and stops
   serving. The page, `scripts/la-gram-renderer/renderer.ts`, is bundled with the kernel and la-gram-canvas.
3. **The model and its metamodels.** The page reads the model into the kernel's observable store, as la-gram holds a
   model, and loads the metamodels the model declares: first from the `--metamodels` folders, which it indexes as
   la-gram indexes an upload ([A metamodel of your own](#a-metamodel-of-your-own)), then from the kernel's own assets
   (the core, ArchiMate 3.2 and 4, Basic, decision records, architecture processes), then from the notation pack
   (BPMN, BPMN Lite, C4, UML, LeanIX, Backstage). Only a metamodel none of these has is asked of the network, at its
   IRI. Of a language the pack has, the rest — shapes, viewpoints, reference data — is not asked for at all, since no
   drawing reads it, so a site is drawn the same with a network and without one.
4. **The drawings.** For each context the kernel's palette generator gives the types' notation, as la-gram's palette
   has it, and `renderCompleteDiagramPreview` draws each view for it. It returns when the view's pictures, icons and
   line ends have loaded, so that each is in the drawing. It waits up to 10 seconds for one that does not load, and
   later drawings do not wait for that one again. Each drawing goes back as soon as it is made, with the IRIs of the
   shapes and lines in it. The page marks each shape and line with its fragment (`{view}#node-…`), links it to its
   concept's page, and names the notation's pictures by their IRIs at meta.linked.archi, as the built-in renderer
   does. A picture from a folder is linked to its copy in the site. A view with annotation layers is drawn several
   times, and the drawings are merged into one ([Annotation layers](#annotation-layers)).
5. **On the view's page.** `HtmlPageGenerator` puts the drawings in the page where the built-in renderer's would be:
   the links made relative to the page, the fragments as ids on the drawing shown first, a context that draws the
   view alike sharing its drawing. A view la-gram draws nothing of — its nodes neither elements nor figures la-gram
   knows — has no diagram, and its shapes are listed; a shape a drawing leaves out is listed under *Shapes not
   drawn*.

The log says how far it has got: the model read, the metamodels loaded, the palettes made, and every hundred views
drawn, at `INFO`. When the many drawings of a view with annotation layers take long, it says every 30 seconds how many
of them are made. Parts of a metamodel that were not loaded and that no drawing reads are named in one `INFO` line;
anything else that went wrong is a warning. The run stops with an error, with the last lines of Chrome's log, when
Chrome stops, when the page has said nothing for two minutes, or when the drawing has taken thirty minutes.

Chrome ends with the run, and its profile is deleted. That also holds when the run fails, and when rdf2docs itself is
stopped while Chrome draws, for example with Ctrl+C, `kill` or `timeout`. It does not hold for `kill -9`, which gives
Java no chance to end Chrome. The profile is a folder `rdf2docs-chrome…` in Java's folder for temporary files.

Chrome runs inside its sandbox where it can. As root it is started without one, since Chrome will not run as root
inside it; and where it reports that it has no sandbox — in a container run as another user, whose seccomp profile
refuses Chrome the user namespaces its sandbox needs — it is started again without one. The page is rdf2docs' own,
served with the model alone.

### Annotation layers

An annotation layer is an `arch-vis:Overlay` of the model. It holds annotations, which are notes, shapes and lines
drawn over a diagram, and highlights, which are styles laid over what is in the diagram. A view's page has one drawing
for each presentation context. The drawing holds all the layers, and the page shows any of them by hiding the rest.

1. **Which layers a view has.** `AnnotationLayers` reads them from the view's nodes and lines and from the styles laid
   over these (`arch-vis:inOverlay`). It sorts them by name, as la-gram lists them. la-gram draws the first one on top.
   In the drawings a layer is known by its number in this list.
2. **Which drawings are made.** la-gram draws a view with the layers it is told to draw. The renderer page has it draw
   the diagram alone, the diagram with each single layer, and the diagram with all layers. When several layers
   highlight the same element, that element may look different for each combination of them, so the page asks for these
   combinations too. If a view needs more than 128 of them, the page leaves them out: an element then has a look for
   each layer alone and one for all of them together, and the run warns about it.
3. **How they are merged.** `scripts/la-gram-renderer/layers.ts` starts from the diagram alone. It adds the
   annotations from the drawing with all layers, which has them in la-gram's order. It gives each highlighted element
   and line a visual for each look that differs. Shades, line ends and other definitions are written once, at the start
   of the drawing. la-gram defines a shade in the shape that uses it, so a shade could otherwise be lost for the rest
   of the drawing when *Download SVG* removes that shape.
4. **How the parts are marked.** An annotation has the number of its layer in `data-overlay`. The visual of a highlight
   has the numbers of the layers that give it in `data-highlight`. `data-box` on the `<svg>` is the area of the diagram
   alone, and `data-box-<n>` the area with layer `<n>`. Whatever is hidden when the page opens has the class `hidden`,
   so the page also opens right without JavaScript.
5. **What the page does.** `diagram.js` hides the annotations of the layers that are not ticked. For each highlighted
   element it shows the visual that names the most layers, all of them ticked. It gives the viewport the area around
   the areas of what is shown. *Download SVG* removes the hidden parts and the marks, so the file saved is the drawing
   that la-gram makes for the same layers.

`diagram.svg` is la-gram's own drawing of the view as its page opens (`POST /opened`), without hidden parts or marks.

The built-in renderer writes the same marks for annotations, each layer in a group of its own. It does not draw
highlights.

## The notation

The diagrams, the type icons, the graph's figures and the lists' groups come from the visual notation of the
model's languages — the `arch-vis:` vocabulary of the Linked.Archi metamodels, read as the
[Visual Notation Guide](https://meta.linked.archi/docs/guide/visual-notation-guide/) has it. la-gram's renderer
draws the views with la-gram's own code ([Drawing the views](#drawing-the-views)). The code in
`src/main/kotlin/archi/linked/rdf2docs/notation/` is a port of the notation layer la-gram draws with: it gives every
run its type icons, the graph's figures and the lists' groups, and it is the built-in renderer, which draws the
views with `--renderer built-in` or where no Chrome or Chromium is found:

| Kotlin | Ported from | What it does |
|---|---|---|
| `Notation.kt` | kernel `metamodel-manager/notation.ts` | Reads notation sets, element and relationship styles, a notation's own shapes, label expressions, decoration symbols |
| `NotationPack.kt` (`NotationStyles`) | kernel `metamodel-manager/notation-resolver.ts`, la-gram `ui/canvas/notation-styles.ts` | The lookup: the active set, the fallback layers, a descriptor based on another (`arch-vis:basedOn`), the class's own picture, the nearest superclass, the defaults |
| `MetamodelFolders.kt` | kernel `metamodel-manager/asset-sources.ts` (`UploadedAssetSource`) | Reads the `--metamodels` folders: finds a document by the IRIs it can be referred to by, and an icon's image by its IRI |
| `Appearance.kt` | kernel `model-manager/appearance.ts` | A node's or a line's own look (`arch-vis:style`), its colours read as meant |
| `ModelLabels.kt` | kernel `context-names.ts`, `element-pictures.ts`, `label-expression.ts` | A concept's name and picture for a presentation context, and label expressions |
| `AnnotationLayers.kt` | la-gram `ui/canvas/annotating.ts` (`overlaysInOrder`) | A view's annotation layers, with their names and in la-gram's order |
| `Shapes.kt` | la-gram `ui/canvas/notation-shapes.ts` | The core shapes, a notation's own shapes from their path templates, badge placement, label wrapping and layout, end markers, type icons |
| `DiagramRenderer.kt` | la-gram `ui/canvas/rdf-renderer.ts` | A view as SVG: the three rendering modes, the figures (group, note, shape, reference), nesting, lines docked on the outlines drawn, the annotation layers |
| `GlyphInsides.kt` | la-gram `ui/canvas/glyph-insides.ts` | A glyph for an element that is drawn as its glyph alone: the glyph cut to what it paints, with lines that keep their width, and its insides, which are filled with the element's colour |
| `GlyphPainter.kt` | none: la-gram measures in the browser | What a glyph paints of its view box, measured by drawing the glyph with Java's 2D graphics |

The **notation pack** is the languages' Turtle files, in `src/main/resources/notation/`, laid out as
`https://meta.linked.archi/` is published: for each language its manifest, ontology, notation, presentation contexts
and taxonomy. A run loads the core and the languages the model's IRIs are in, the model's own metamodels first, and
before them the metamodels of the `--metamodels` folders it uses. la-gram's renderer takes from it the languages the
kernel does not bundle. `scripts/sync-notation.sh` refreshes the pack from Linked.Archi Meta, as meta-index assembles
it ([the notation pack](03-devops.md#the-notation-pack)).

**The notation's pictures are meta.linked.archi's.** A glyph (`arch-vis:iconSymbol`), a type's picture
(`arch:prefVisNotation`) and a decoration's symbol (`arch-vis:decorSymbol`) are IRIs under
`https://meta.linked.archi/`, which serves them; the pages show them there, and nothing is copied into the jar or the
site, with two exceptions. The images of a `--metamodels` folder are copied into the site
([A metamodel of your own](#a-metamodel-of-your-own)). And where an element is drawn as its glyph alone
(`arch-vis:IconCentric`), the drawing holds the glyph itself, filled with the element's colour.

The text of such a glyph is read when a view is drawn. la-gram's renderer reads it in its page. The built-in renderer
reads it from the files that the jar carries for la-gram's renderer, which are laid out as meta.linked.archi publishes
them, so it asks the network for no glyph of a language that the jar carries. It reads a glyph of a `--metamodels`
folder from that folder, and any other glyph of meta.linked.archi's from there (`SiteIcons.text`). la-gram draws the
glyph from the part of its view box that it paints, and measures that part by drawing the glyph in the browser. Java
has no SVG renderer, so `GlyphPainter.kt` draws the glyph with Java's 2D graphics for the measure. It draws the parts
that the notations' glyphs are made of, and does not measure a glyph with any other part
([la-gram's renderer](04-current-state.md#la-grams-renderer)).

A decoration's symbol is drawn inside a line's marker, in the line's colour, so its content is read when a view is
drawn. la-gram's renderer reads it from the kernel's assets in the jar. The built-in renderer reads it from
meta.linked.archi (`Published.kt`), once a run. When meta.linked.archi cannot be reached, the marker has the same
decoration's built-in geometry.

**Presentation contexts.** A context may name another notation set (`arch:usesNotationSet`), and the model may
give an audience its own names (SKOS-XL labels), pictures (`arch:altVisNotation`), label expressions and looks
(a style with `arch:inPresentationContext`). A view's page draws the view for the default context —
`--presentation-context`, else the language's notation — with its shapes' fragments as ids, and for each other
context that draws it differently a second drawing, shown when the context is chosen.

**Type looks.** `TypeLooks` gives each type its icon: what meta.linked.archi publishes for it, as published. That is
the type's picture (`arch:prefVisNotation`), its whole figure, drawn 32 × 16; else its glyph (`arch-vis:iconSymbol`)
alone, 16 × 16; else its shape in its fill and line colours, drawn from its notation (`Shapes.elementIconDataUri`, a
port of la-gram's `elementIconDataUri`), also 16 × 16. A type that no notation describes has no icon, but an empty
place so that names line up. A relationship type without a picture is its whole line, drawn from its notation
(`Shapes.relationshipIconDataUri`, a port of la-gram's `relationshipIconDataUri`): a 24 × 24 SVG, a short diagonal
from the source at the lower left, in its line style and colour, with both ends' decorations at three quarters of
their size — a `data:` URI, so that its markers' ids are its own. A relationship type with no notation is a plain line.
A view has the tree's mark for one: ▦, ☰ for a catalogue, ▤ for a matrix.
An IRI meta.linked.archi answers 404 or 410 for is passed over for the next choice, in the icons and in the
diagrams' badges alike: `Published.serves` asks once a run (a `HEAD` request), and when meta.linked.archi cannot be
reached the IRIs are linked unchecked, and the run says so once. It also gives the graph each type's glyph, picture,
shape and colours, and each type its group: the taxonomy concept that has it as `skos:narrower`, a layer or domain
first, ordered as the taxonomy's ordered collection lists them.

## A metamodel of your own

A model may be on a metamodel that rdf2docs does not carry: one that is not published, or not published yet.
`--metamodels <folder>` gives rdf2docs the metamodel's files, and `MetamodelFolders` reads each folder the way
la-gram reads a folder given to *Upload metamodel or asset files…*, which the kernel's `UploadedAssetSource` reads:

- It reads every Turtle, TriG and N-Triples file and every image in the folder and its subfolders, and tells a
  file's format by its last extension, so a backup such as `notation.ttl.orig` is not read. It leaves out a file that
  describes a model (an `arch:Model`) and no metamodel, so a model can be kept beside its metamodel. A `.jsonld`,
  `.rdf`, `.owl` or `.nq` file, which la-gram reads, is left out with a warning. A `.json` file, which la-gram reads
  as JSON-LD, is left out without one.
- It leaves out a hidden file or folder, one whose name starts with a dot, as la-gram does. It warns about a hidden
  RDF document or image, and about a hidden folder that has one, but not about others, such as `.DS_Store` or `.git`.
- It leaves out a symbolic link, to a file or to a folder, with a warning, so that a folder cannot bring files from
  outside it into a site. It also leaves out, with a warning, an SVG image that could run a script when it is
  opened by itself: one with a script, a frame or an embedded object, an event handler attribute or an animation of
  one, a `javascript:` link, XSLT, or a style sheet instruction, before its root element or inside its DOCTYPE; one
  that is not well-formed XML; or one beyond the XML parser's limits on entities, depth and attributes. The site
  would carry a copy of such an image.
- It finds a document by an IRI the document says it is (its ontology, its version, its concept scheme or its
  manifest), by the document such an IRI is in, by an IRI the document types, or by that IRI's namespace. So a
  manifest can name its parts by any of their IRIs, wherever their files are in the folder.
- It refuses two folders that hold the same document, and names both files, because which one counted would
  otherwise depend on the order of the options; a folder given twice; and a folder inside another folder given. The
  run stops with exit code 2 before it writes anything, as it does for a path that is not a folder and for a
  document that does not parse.

A run uses the folders' metamodels that the model declares (`arch:modelConformsToMetamodel`) and those whose types
the model uses. Of each, it reads the manifest, the ontology, the taxonomy, the notation set, the presentation
contexts, the notation sets those contexts use, and what they import, where a folder has it. They come before the
notation pack's languages, and a folder's copy of a document the pack carries is read in place of the pack's. The
types then have the metamodel's names, groups and icons wherever a type is shown, and a view's *Presentation* list
offers its presentation contexts. A type that extends a published language's type, with a descriptor based on that
type's (`arch-vis:basedOn`), is drawn as the published type is, with the values its own descriptor gives in place
of those.

**Its icons are copied.** An icon whose IRI matches an image of a folder is copied to
`html/_assets/metamodels/<n>/<path>`, where `<n>` is the folder's number in the order of the options, and the pages
link the copy by a relative path, so the site also works opened from disk. A run removes `html/_assets/metamodels/`
first and copies the images again, so a site made again has the folders' images as they are now, and none that an
earlier run copied. An IRI matches the image at the same path
under the metamodel's base, as the kernel's `resourcePathFor` matches it; failing that, the image with the icon's
file name, when the folders have only one.
An icon under the base of a folder's metamodel that the folder has no image for is neither shown nor asked for: the
next choice is taken, as for an icon meta.linked.archi does not serve, and the run lists such addresses in one line.
The base is that of the metamodel's manifest, its IRI up to the last `/`. So a manifest directly under a host
(`https://host/name#X`) has the whole host as its base, and no image on that host is shown unless a folder has it.
A base under meta.linked.archi is not claimed: meta.linked.archi publishes its metamodels' images, so such an icon is
shown from there when meta.linked.archi serves it. An address is matched as a browser reads it before asking for it,
with its percent-encoded letters, digits and `-._~` decoded, as a server reads them, and with each run of slashes in
its path read as one, as nginx and Apache read it: capitals in the scheme or the host, an address that starts with
`//`, doubled slashes, `..` and `%2e` segments, backslashes, a user name, the default port or a trailing dot of the
host do not lead around the base.
la-gram claims a manifest's base only when another of the folder's documents is under it, so for a metamodel kept in
one file it would ask for such an icon; rdf2docs claims the base for that metamodel too.

**Its IRIs are not linked.** A page names a type, a property, the metamodel itself or the viewpoint that a view
conforms to without a link when it belongs to a folder's metamodel, because nothing may answer at its IRI. The IRI is
shown on hover. The results of a query on the SPARQL page do the same. An IRI belongs to a folder's metamodel when it
is a document of the folder, or is in a namespace that one of these documents declares things in, whether or not the
site's pages are made from that document (`MetamodelFolders.describes`). An IRI under meta.linked.archi keeps its
link, because the published languages are there.

**la-gram's renderer is given the same folders.** `LaGramRenderer` serves their files under `metamodels/<n>/` and
lists them in the job. The page indexes them in an `UploadedAssetSource` that is asked before the kernel's own
assets and the notation pack, as la-gram asks an upload first, and asks the network for nothing under a folder
metamodel's base. An image a drawing names is linked to the site's copy. An image under a folder metamodel's base
that no folder has is left out of the drawing, and the run lists such addresses in one line.

**A site shows what it is made with.** A site made with a metamodel that is not published shows the metamodel's
name, its type names, groups, presentation contexts, notation and type IRIs to anyone who can open the site. It
carries copies of the folder's images that its pages show, under `_assets/metamodels/`, as they are in the folder,
and none of the metamodel's RDF documents. Where such a site is published is the publisher's choice.

## Shapes and parts

A converter writes a view's shapes (`archvis:ArchNode`, `archvis:Link`), their styles and points, and the
parts of a resource (property pairs, folder entries, tags, route cells), each with an IRI under its owner.
None of them is an architecture concept, and none gets a page. A shape is a fragment of its view's page,
where the diagram gives it its fragment as `id`, and a part is shown on its owner's page.

---

## HTML directory structure and converter alignment

`rdf2docs` is model-agnostic: it strips the `--base` prefix from every IRI in the graph to derive the
output path. The directory structure therefore reflects the IRI layout the converters mint, which DD-41
fixes for every Linked.Archi tool: a model's namespace is `{base}{notation}/{modelId}/`, and in it are
`model` for the model, `{kind}/{id}` for each resource in its own right, `{view}#node-{id}` and
`{view}#link-{id}` for the shapes of a view, and `{owner}/{part}` for a part (`{shape}-{part}` for a shape's).

### How paths are derived

```
IRI:  https://example.org/la/model/payment-platform/element/id-ba-merchant
base: https://example.org/la/
→     html/model/payment-platform/element/id-ba-merchant/index.html

IRI:  https://example.org/la/bpmn/order-domain/element/Task_CheckInventory
base: https://example.org/la/
→     html/bpmn/order-domain/element/Task_CheckInventory/index.html
```

Converters given the same `--base` write their models side by side, one directory per notation and model:

```
html/
  model/payment-platform/            ← ArchiMate ({notation} is "model"; the platform passes "archimate")
    model/
    folder/…                         ← folders have no page; the index shows them
    element/id-ba-merchant/
    relationship/id-rel-1/
    view/id-v1/
  bpmn/order-domain/                 ← BPMN
    element/Task_CheckInventory/
    relationship/Flow_1/
    view/order-fulfillment/
  backstage/payment-catalog/
    element/component/default/payment-api/   ← a Backstage id is three segments, so three directories
  provenance/
    run/…  agent/…  source/…
```

### Folders

The ArchiMate Exchange format carries an explicit `<organizations>` folder hierarchy, and the converter
emits `arch:Folder` nodes that mirror the modeller's own organization. The other converters give each model
a root folder, `{ns}folder/am-root`, with *Elements*, *Relationships* and *Views* folders under it, placed in
the root by `dcterms:isPartOf`. The model tree shows either, in its *Folders* grouping.

### Views

| Aspect | ArchiMate | BPMN |
|---|---|---|
| Model granularity | One model = one Exchange XML file | One model = one `.bpmn` file, or several named by a diagrams index |
| View IRI | `{ns}view/{id}` | `{ns}view/{id}` with the id a diagrams index gives; else, for a collaboration, its first process (`{ns}element/{processId}`); else `{ns}view/{diagramId}` |
| Shapes | `{view}#node-{id}`, `{view}#link-{id}` | The same, with the BPMNDI shape and edge ids |
| Pages | One per view | One per view; a process that is its view has one page, which shows the diagram |
