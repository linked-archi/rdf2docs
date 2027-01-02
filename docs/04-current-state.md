# Current State

This page describes the state of `rdf2docs` after validating the issues reported against it
([Validated issue status](#validated-issue-status)). It distinguishes current behavior from
legacy converter behavior and records what has been implemented, verified, and left open.

**Status date:** 2026-11-25; la-gram's renderer, the container image's Chromium and the faster subject scan,
2026-12-05; a metamodel of your own (`--metamodels`), a descriptor based on another (`arch-vis:basedOn`) and the
libraries with published security advisories raised, 2026-12-23; links only to pages that exist, the drawings of a
compressed model and the refreshed notation pack, 2026-12-25; a model in a ZIP archive refused, 2026-12-26;
annotation layers and la-gram's canvas 0.7.0, 2026-12-30; la-gram's renderer built from the released packages,
2027-01-01; the built-in renderer's glyphs and names as la-gram 0.7.0 draws them, the container image's font cache,
the two output options without a value, the Chrome of a run that is stopped, the links and the hidden files of a
metamodel of your own, the message of a run without a network, and this page's version set by the release script,
2027-01-02  
**Application version:** `0.5.3`, released on 2027-01-02  
**Implementation status:** the 2026-12-23 changes are released, in `0.4.0` and `0.4.1`; the 2026-12-25 changes are
released, in `0.4.2`; the 2026-12-26 changes are released, in `0.4.3`; the changes of 2026-12-30 and 2027-01-01 are
released, in `0.5.0`; the 2027-01-02 changes are released, in `0.5.1`, `0.5.2` and `0.5.3`, except those to the links
and the hidden files of a metamodel of your own, to the message of a run without a network and to the release script,
which are not released yet

## Summary

`rdf2docs` currently:

- reads Turtle and TriG datasets produced by the current Linked.Archi converters;
- generates static, dereferenceable HTML pages and `facts.ttl` sidecars, laid out as DD-41 has it: a page
  for each resource in its own right, chosen by type, a shape as a fragment of its view's page, a part on
  its owner's page;
- shows where each resource came from, read from the converters' PROV statements;
- draws each view with la-gram's renderer, la-gram's own drawing code, in headless Chrome or Chromium — where there
  is none, with its port of la-gram's notation, from a notation pack of the Linked.Archi languages carried in the
  jar — with a switch between the language's presentation contexts, zoomed and panned in its viewport;
- shows the annotation layers of a view, which la-gram draws over a diagram, one by one with tick boxes: hidden when the
  page opens, or shown with `--show-annotations`;
- shows the model tree on the left of the index and every resource's page, built as la-gram's Model Explorer is,
  and the *Models* and *Folders* menus in every page's header;
- shows the notation's icons, glyphs and pictures where meta.linked.archi publishes them: none is copied;
- documents a model on a metamodel it does not carry, such as one that is not published, from the metamodel's files
  given as a folder (`--metamodels`), whose icons it copies into the site;
- shows each concept with its type's icon, lists by folder or by type in collapsible, sortable, filterable groups;
- writes a graph page drawn by D3 or Cytoscape.js, a SPARQL page that runs Oxigraph in the browser, an RDF page
  showing the model's TriG by named graph, and `model.trig`; every page works served or opened from disk;
- generates AI context Markdown partitioned by model for multi-model datasets, the model read from the
  triples;
- isolates per-resource HTML failures instead of aborting an entire run;
- links a name only when there is a page to open, and shows the name of a resource without a page as text;
- reports skipped resources and AI-context partitions in `generation-stats.md`;
- uses RDF4J 6.0.0, matching `converters/linked-archi-converters`;
- requires JDK 25 to build and run, and Chrome or Chromium to draw with la-gram's renderer, which the container
  image has;
- ignores `bin/`, which is generated IDE output rather than source.

The last release is `0.5.3`. With it, `--ai-context` and `--html-pages` turn their output on when they are given without
a value, and Chrome ends with a run that is stopped. Since `0.5.2` the container image has a cache of its fonts that
every user can read, so a run as a user other than root prints no Fontconfig error. Since `0.5.1` the built-in renderer
draws a shape's glyph and name, and an element that is drawn as its glyph alone, as la-gram 0.7.0 draws them. Since
`0.5.0` a view's page shows and hides the view's annotation layers, and a view opens without them unless the site is
made with `--show-annotations`. The views are drawn with la-gram-canvas 0.7.0. A type without a published icon is shown
as its shape, and the index page lists what is in the folders of a model saved by la-gram.
`0.4.3` refuses a model in a ZIP archive, and Java prints no warning for a model compressed with zstd. `0.4.2` links a
name only when there is a page to open, draws the views of a compressed model and has the notation pack of core 0.9.0.
`0.4.1` raised the libraries with published security advisories to versions with the fixes. `0.4.0` brought a metamodel
of your own (`--metamodels`) and a descriptor based on another (`arch-vis:basedOn`).

## Build and runtime baseline

| Concern | Current state |
|---|---|
| Java | JDK 25 for both build and runtime |
| Kotlin | 2.4.21 |
| Gradle wrapper | 9.9.4, whose download it checks against the checksum in `gradle/wrapper/gradle-wrapper.properties` |
| Shadow plugin | `com.gradleup.shadow` 9.6.1 |
| RDF4J | 6.0.0, managed through the RDF4J BOM |
| Libraries RDF4J brings | the BOM's versions, except five raised in `build.gradle.kts` for published security advisories: Jackson 3.3.1, Apache HttpClient 5.6.4, Guava 33.8.0-jre, zstd-jni 1.6.0-3 and brotli4j 1.24.0 |
| CLI library | Picocli 4.7.7 |
| Supported RDF input | Turtle (`.ttl`) and TriG (`.trig`), which may be compressed with gzip or zstd (`.trig.gz`, `.trig.zst`); a ZIP archive is refused |
| Fat JAR | `build/libs/rdf2docs-<version>-all.jar` |
| Views drawn | la-gram's renderer: `@linked.archi/la-gram-canvas` `0.7.0` on `@linked.archi/kernel` `0.1.19`, built into `src/main/resources/lagram/`, in headless Chrome or Chromium; else the built-in renderer |
| Building la-gram's renderer again | Node 22 or later (`scripts/la-gram-renderer/build.sh`) |

Build with:

```bash
./gradlew clean build
```

Run with a Java 25 runtime:

```bash
java -jar build/libs/rdf2docs-<version>-all.jar generate \
  --input model.trig \
  --output-dir output \
  --base https://example.org/architecture/
```

RDF4J 6.x classes use Java class-file version 69. Running the fat JAR with Java 21 fails with
`UnsupportedClassVersionError`; this is expected rather than a packaging defect.

Gradle does not download a JDK automatically. For a Homebrew JDK that Gradle cannot discover, set the
following in the user-level `~/.gradle/gradle.properties` rather than in the repository:

```properties
org.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

## Current output behavior

### AI context

For a dataset containing one model, the generator writes one document:

```text
output/
└── ai-context.md
```

For a dataset containing multiple models, it writes an index plus one partition per model:

```text
output/
├── ai-context.md
└── ai-context/
    ├── bpmn-order-fulfillment.md
    ├── model-payment-platform.md
    └── plantuml-shop.md
```

`ai-context.md` remains the stable entry point. In a multi-model run it lists each partition and its
view, element, and relationship counts.

Each partition is ordered for consumption rather than alphabetically across all resource types:

1. the model;
2. views;
3. elements, grouped by specific RDF type;
4. relationships, grouped by specific RDF type;
5. the model's documentation sections, quoted.

Provenance records and former names are not in it.

Generic types such as `arch:Element`, `arch:ModelConcept`, and `arch:QualifiedRelationship` are used
only when no more specific type is available. An unlabeled relationship is headed by its endpoints,
for example `Customer → Web Shop`, instead of by an opaque synthesized IRI segment.

A resource is in the partition of the model it states with `arch:inModel`, else of the model whose
namespace (`vann:preferredNamespaceUri`) its IRI is in. The partition is named by that namespace below the
base. It was the IRI's path less its last two segments, which put each Backstage element, whose id has
three segments, in a partition of its own: a graph merged from five converted models gave 47 partitions,
and now gives 5. When `--model-id` has already folded the model into `--base`, all matching resources
remain in one document.

### HTML pages

HTML output remains under `output/html/`:

```text
output/html/
├── index.html
├── style.css
└── <relative-resource-IRI>/
    ├── index.html
    ├── facts.ttl
    └── diagram.svg      ← a view with geometry: the drawing that index.html shows when it opens
```

The directory path is the resource IRI relative to `--base`, decoded. It is deliberately not shortened or
hashed: the page URL is intended to be the resource IRI.

A page is for a view, relationship, element, model, documentation section, provenance record or former
name, chosen by type ([the rules](02-output-format.md#which-resources-get-a-page)). A shape has no page: its
view's page draws the diagram inline and gives each shape its fragment as `id`, so `{view}#node-{id}` opens
the page at the shape. A part has no page either, and is shown on its owner's page.

Generation uses parallel batches. Each batch opens its own RDF4J repository connection because a
connection is not thread-safe and must not be shared by concurrent coroutines. The shared label cache
is a `ConcurrentHashMap`.

### Failure isolation and reporting

A resource that cannot be represented as a filesystem path no longer terminates the run. The primary
known case is one IRI path segment longer than 255 UTF-8 bytes, the portable limit used by the
generator.

For such a resource, `rdf2docs` now:

1. logs a warning containing the IRI and reason;
2. skips only that resource page;
3. continues generating all other pages;
4. exits successfully if no run-level error occurs;
5. lists the resource under **Skipped resources** in `generation-stats.md`.

The generator does not shorten the path because that would break the page-URL-to-resource-IRI
identity. The resource remains present in the AI context, and the site shows its name without a link
([Resources without a page](02-output-format.md#resources-without-a-page)).

`generation-stats.md` currently reports:

- elements extracted;
- views extracted;
- relationships extracted;
- HTML pages generated;
- resources skipped;
- AI context partitions;
- phase timings and total duration.

## RDF4J alignment and fat-JAR services

`rdf2docs` previously used RDF4J 5.1.0 while the current converter monorepo used 6.0.0. It now consumes
RDF4J 6.0.0 from the BOM, so the generator and current converters agree on the RDF version they can
read and write, including RDF 1.2 support introduced in RDF4J 6.

The legacy standalone converter repositories are still on other versions:

| Component | RDF4J version |
|---|---:|
| `converters/linked-archi-converters` | 6.0.0 |
| legacy `converters/archimate` | 5.3.1 |
| legacy `converters/bpmn` | 5.2.2 |
| legacy `converters/plantuml` | 5.2.2 |
| `generators/rdf2docs` | 6.0.0 |

The fat JAR contains explicit service-provider files for RDF4J Turtle, TriG, and N-Triples parser and
writer factories under `src/main/resources/META-INF/services/`. These declarations are required
because shading discards RDF4J's JPMS `module-info` service declarations. `mergeServiceFiles()` alone
cannot restore declarations that are not supplied as ordinary service files.

Without the explicit files, the classes are present in the fat JAR but RDF4J's registry fails with
errors such as:

```text
UnsupportedRDFormatException: Did not recognise RDF format object Turtle
```

## `bin/` directory

`bin/` is not a second source tree and is not used by Gradle. It is generated by the Eclipse JDT
language server used by Java support in VS Code-based editors. JDT imports the Gradle source sets and,
because it does not compile Kotlin, copies `.kt` files as resources into `bin/main` and `bin/test`.
The result looks like a duplicate of `src/` because it is one.

Current policy:

- `src/` is the source of truth;
- Gradle output is under `build/`;
- `bin/` may be deleted at any time;
- `bin/` is listed in `.gitignore` because the language server can recreate it;
- changes must never be made in `bin/`.

## Validated issue status

The original issue report mixed defects in `rdf2docs` with behavior from the legacy standalone
converters. The current status is:

| Issue | Current conclusion |
|---|---|
| 1. Whole run aborts on over-long IRI segment | Confirmed against pristine `rdf2docs` HEAD; fixed with per-resource failure isolation and per-batch connections |
| 2. PlantUML relationship ids use endpoint pair only | True of legacy standalone converter; current converter adds label or relationship kind as a discriminator |
| 3. Distinct PlantUML messages collapse | Cross-file collision was possible in the legacy converter; fixed by the current relationship-id discriminator |
| 4. State transitions emitted as associations and `[*]` untyped | True of legacy converter; current converter emits `uml:Transition`, `uml:Pseudostate`, and `uml:FinalState` |
| 5. BPMN data output association lacks source | True of legacy converter; current converter resolves implicit output source and input target from containment |
| 6. RDF4J versions are split | Confirmed, but there were four versions rather than two; `rdf2docs` is now aligned with the current converter monorepo |
| 7. AI context is too large | Confirmed; fixed by per-model partitioning and a stable index |

## Remaining limitations and open work

### Converter parts with IRIs

Resolved on 2026-11-19, with the converters' DD-41 change. Pages are chosen by type, so a part gets none and
is shown on its owner's page, and a property pair with an IRI is on the *Properties* tab again. ArchiSurance
gives 326 pages, the 325 it gave before the converters named their parts plus its former model IRI's page.

### SHACL result truncation

RDF4J's SHACL engine stops collecting results for one constraint after 1,000 results. The current
converter validator neither raises that limit nor reports that it was reached. Validation totals at or
above that boundary must therefore be treated as lower bounds.

This is a converter validation concern, not an `rdf2docs` generation failure. It is the one item from
the validation work still worth raising upstream.

### Resources without a page

A resource whose IRI cannot be a directory of its own has no page, and its name is not linked. Its statements are on
the RDF page only. The source converter or source model must give it another IRI to make it dereferenceable: a shorter
one, or one without a fragment.

### The notation's gaps and choices

Recorded 2026-11-25:

- **BPMN's flows have no notation.** linked-archi-meta's `bpmn-notation.ttl` describes the BPMN elements but none
  of its relationships, so a sequence or message flow is drawn as a plain line, with no arrowhead. The notation is
  meta's to extend; the diagram follows it.
- **A BPMN event's name is inside its circle,** wrapped to its width, since core-vis has no placement below a
  shape; a 36-pixel event's name wraps a few characters a line.
- **Text is measured, not laid out by a browser.** A label in the notation's own font is wrapped by la-gram's
  estimate, 0.55em a character; one in a font a view sets is measured with the JVM's font metrics. A browser's
  metrics can differ by a few pixels, so a line may wrap one word earlier or later than in la-gram.
- **A picture in a node** (`arch-vis:image`) is fitted to its box, since its own size is not known without loading
  it.
- **Presentation contexts.** ArchiMate's contexts all use its standard notation set, so a view draws alike in each
  unless the model gives an audience names, pictures, label expressions or looks of its own; the page then has one
  drawing for every context.
- **Icons** are what meta.linked.archi publishes for a type: its picture, else its glyph alone. A type with neither is
  its shape in its colours, drawn from its notation as la-gram's palette draws it. A picture is the whole figure, so
  at 32 × 16 it reads as a bar in the type's colours with a small glyph. ArchiMate 4's types have pictures, BPMN's
  tasks and gateways a glyph only. BPMN's events have neither, so a start event is a green circle and an end event a
  red one. Types that no notation describes, such as BPMN's `Definitions`, have no icon. Basic publishes pictures of
  its relationship types, which are shown; ArchiMate's and BPMN's publish none, so each is its line drawn from its
  notation, with its end decorations — BPMN's flows, which have no notation, plain lines.
- **A picture meta.linked.archi does not serve is passed over.** ArchiMate 3.x's ontologies named pictures under
  `https://meta.linked.archi/archimate/v3/img/`, which it answers 404 for; the eleven of the relationship types were
  reached, since 3.2's notation gives a relationship no picture. linked-archi-meta was corrected on 2026-11-25 —
  the element types' pictures are those under `archimate3/icons/` its notation gives, the relationship types have
  none — and the pack refreshed: a 3.2 relationship is drawn as its line, as ArchiMate 4's is. The check
  stays, for any other; it costs a run about 2.5 s (one `HEAD` request a picture or glyph).
- **Offline**, the pages show only the icons that are drawn from the notation, not the published pictures and glyphs. A
  run links the pictures unchecked and draws the lines' end decorations from their built-in geometry rather than their
  published symbols.
- **Cytoscape's PNG export** cannot include pictures from another site, which a browser keeps out of a canvas:
  with meta.linked.archi's pictures on its nodes, *Export PNG* says so rather than saving.

### la-gram's renderer

Recorded 2026-12-05:

- **A bare `arch-vis:Node` is not drawn.** la-gram draws a node that places an element, and a figure it knows: a
  group (`ContainerNode`), a note (`LabelNode`), a reference to a view (`ViewReferenceNode`), a shape. A node of no
  kind is left out of the drawing and listed under *Shapes not drawn*, and a view of nothing else has no diagram.
  Earlier ArchiMate conversions wrote an exchange file's notes and references to views so; the built-in renderer
  draws such a node as an empty box. sample-models' ArchiSurance, its ArchiMate part converted again on
  2026-12-05, has none: its 70 views with a layout are all drawn.
- **BPMN pools cover the tasks in them.** A converted BPMN view places its pools, lanes and tasks side by side, not
  nested, and no converter writes a drawing order yet. Drawn by IRI (DD-45), a pool or a lane whose DI id sorts
  after a task's covers it: ArchiSurance's *Handle Claim* shows two of its tasks. The converters are to write the
  file's order as the drawing order.
- **Crossing lines** are drawn in the order the kernel reads them: by IRI, whichever store holds the model. The
  placement of an element placed twice that keeps the element's IRI is chosen in the same order.
- **The drawings take most of the time.** Measured on 2026-12-30 for ArchiSurance's 70 views and 9 presentation
  contexts: the model is read in 0.2 s, the metamodels in 0.3 s, a palette for each context in 1 s, and the drawings are
  made in 5 s, which is about 8 ms for each. The whole site takes 12 to 14 s, as it does with `0.4.3`.
- **Chrome or Chromium is needed** for la-gram's drawings. Without one, the default draws with the built-in
  renderer, and says so.
- **The renderer is a build of la-gram's packages**, kept in the jar: a new la-gram-canvas or kernel reaches the
  drawings when it is built again ([Build and DevOps](03-devops.md#la-grams-renderer)).

Recorded 2027-01-02:

- **The built-in renderer measures a name in Java's sans-serif font**, and la-gram measures it in the browser's. Both
  estimate how wide most names are, in the same way. They measure a name where a few units decide: between slanted or
  curved sides, and beside a cut corner or the glyph in it. There the built-in renderer can draw a name a fraction of a
  unit to the side of where la-gram draws it, or break it at another word. In the drawings of the seven sample models,
  made on macOS, 9 of the 1,226 shapes have their name up to 0.7 units to the side, and 3 have it broken at another
  word. Java's sans-serif font is not the same font on every computer, so the built-in renderer draws the same
  model a little differently on a computer with other fonts. In the five drawings of Santa's Workshop, the
  container image breaks 2 of the 138 texts at another word than macOS does and draws 2 up to 3.2 units to the
  side. It also makes the white box behind the name of each of the 9 lines 0.8 to 3.8 units wider.
- **The built-in renderer measures what a glyph paints with Java's 2D graphics**, and la-gram measures it in the
  browser. An element that is drawn as its glyph alone is drawn from the part of the glyph's view box that the glyph
  paints. To find that part, la-gram draws the glyph 320 pixels across and reads the pixels back, and the built-in
  renderer does the same with Java's own drawing. Of the 104 glyphs that the jar carries, 102 are measured as Chrome
  measures them. The *process* glyph of ArchiMate 3 and of ArchiMate 4 is measured one pixel shorter at the top and at
  the bottom, because Chrome smooths the tip of the arrow more than Java does. In a box 55 units high, the lines of that
  icon are less than a fifth of a unit from where la-gram draws them. A glyph with a part that the built-in renderer
  does not draw for the measure is not measured, and is drawn from its whole view box, with the room that it leaves
  around what it draws. Those parts are text, a stylesheet, a picture, a part used by reference, a nested `svg`, a clip
  path, a filter and a marker. A glyph with more than 20,000 parts, or more than 256 parts with a mask, is not measured
  either.
- **The built-in renderer reads the glyph of an element that is drawn as its glyph alone from three places**: the files
  that the jar carries for la-gram's renderer, a `--metamodels` folder, and meta.linked.archi. A glyph at another
  address, and one that is not an SVG document, is drawn as it is: stretched over the element's box, but not filled and
  not cut to what it paints.

### Annotation layers

Recorded 2026-12-30:

- **The built-in renderer draws no highlights**, which are the styles that a layer lays over what is in the diagram. It
  draws a layer's notes, shapes and lines. A layer that only highlights has no tick box there.
- **Many layers on one element.** A view gets up to 128 drawings for the combinations of layers that highlight the
  same elements, in each presentation context. Seven layers on one element need all 128. A view that needs more has a
  look for each layer alone and one for all of them together, and the run warns about it. With some of these layers
  shown, an element looks as with the one on top.
- **More drawings take more time.** A view with annotation layers is drawn once without them, once with each layer,
  once with all of them, and once for each further combination that the page needs. Seven layers that highlight the same
  element are the slowest case: a view of 300 elements and 300 lines then takes 9 s for each presentation context, and
  one of 1,000 elements and 1,000 lines takes about 30 s.
- **A hidden layer is in the site.** The page's HTML, `facts.ttl`, `model.trig` and the RDF pages hold what a layer
  says, whether it is shown or not ([Annotation layers](02-output-format.md#annotation-layers)).
- **The order of names** is la-gram's for usual names. For rare letters, such as `Ø`, Java sorts differently from a
  browser, so two layers that overlap can be drawn in the other order.

### A metamodel of your own

Recorded 2026-12-23:

- **A node's own icon on a type without one.** la-gram's canvas draws a node's own icon (an `arch-vis:iconSymbol` in
  the node's style) only when the node's type is drawn with a glyph, or when the node's style also names a rendering
  mode such as `arch-vis:ShapeWithBadge`. The built-in renderer draws it either way.
- **la-gram's renderer loads the metamodels the model declares.** A folder's metamodel whose types the model uses
  but does not declare reaches the pages and the built-in renderer, but not la-gram's drawings, as for the languages
  in the jar. A model should declare its metamodels, and a model on an extension the language it extends as well.
- **A published metamodel the jar does not carry** is given as a folder too. The pages and the built-in renderer do
  not fetch a metamodel from its IRIs. la-gram's renderer, as la-gram does, asks the network for a declared
  metamodel that no folder, the kernel's assets or the notation pack has, and draws with what it gets. Giving it as
  a folder keeps the drawings off the network and completes the pages.
- **A model's own classes**, kept in its graph with no manifest, have their names and parents from the model, and
  no notation.
- **A type's group** is the taxonomy concept that has the type as `skos:narrower`, else its nearest superclass's
  group. A taxonomy that links a class to its concept only by `rdfs:seeAlso` does not place it, so the class takes
  its parent's group, as Linked.Archi Meta's Cloud Platform example's types take ArchiMate's.

### Version and release state

The version is `0.5.3`, in `gradle.properties`, released on 2027-01-02. A release is a tag `v<version>`
pushed to [github.com/linked-archi/rdf2docs](https://github.com/linked-archi/rdf2docs): the release workflow
builds the jar at the tag's version, attaches it and its checksum to a GitHub release, pushes the image
`ghcr.io/linked-archi/rdf2docs` and publishes the demo site ([Build and DevOps](03-devops.md)). The demo site and
`playground/run-sample.sh` read [linked-archi/sample-models](https://github.com/linked-archi/sample-models).

The npm package of the pages' viewport, `@linked.archi/diagram-viewport`, has a version of its own, in
`packages/diagram-viewport/package.json`. A tag `diagram-viewport-v<version>` stages that version on npm
([Releasing the viewport package](03-devops.md#releasing-the-viewport-package)).

### Legacy converters

Only `converters/linked-archi-converters` reflects the corrected PlantUML and BPMN behavior described
above. Running the legacy standalone converter repositories can still reproduce issues 2–5 and can
produce graphs using older RDF4J versions.

## Verification performed

The current working tree was verified with:

1. a clean Gradle build and test run under JDK 25;
2. a multi-model TriG generation run;
3. a Turtle generation run;
4. a single-model run using `--model-id`;
5. a synthetic 314-byte IRI segment reproducing the original path failure;
6. inspection of the fat JAR to confirm RDF4J 6.0.0 and the explicit Rio service providers.

Observed results:

- clean build and tests completed successfully;
- Turtle and TriG inputs completed successfully;
- multi-model AI context produced an index and model partitions;
- single-model AI context remained one `ai-context.md` file;
- the over-long resource was the only skipped resource in the synthetic run;
- the process completed successfully and all representable pages were written;
- the fat JAR registered Turtle and TriG parsing and Turtle sidecar writing correctly.

No new unit tests were added as part of the validation work. The existing test suite passed, and the
new behavior was exercised through the end-to-end runs above.

The DD-41 work of 2026-11-19 was verified with:

1. `StaticPublishingTest` and `PagePathsTest`, which run the generator on a graph cut down to one of each
   kind of thing: which resources get a page, the shape fragments, the bend point order, the parts on their
   owner's page, provenance, the AI context partitions, and the IRIs that cannot have a page;
2. the converters' playground models, converted by the converters' DD-41 build: `payment-platform.xml`
   gives 30 pages and ArchiSurance 326, every element, relationship and view of ArchiSurance has a page
   and none of its shapes does, and `id-ba-merchant`'s page lists `leanixUrl` and `costCenter`;
3. a link check over the sites generated from the ArchiMate, BPMN, LeanIX, Backstage, Structurizr and
   PlantUML playground models: every internal link opens a file, every fragment has its `id`, and no page
   has an `id` twice;
4. a graph merged from five converted models, whose AI context has one partition per model.

The notation, graph, SPARQL and RDF work of 2026-11-25 was verified with:

1. `NotationTest`: template expressions, a notation's own shapes and their fallback, label wrapping and badge
   placement, the notation lookup (a language's notation, the core's for a core relationship, a superclass's),
   the presentation contexts offered, label expressions, a view drawn in its notation with its own look and its
   lines' published end symbols, a context that draws a view differently as a second drawing with the fragments
   on the shown one only, and the data pages' files; with `StaticPublishingTest`, whose bend point test now reads
   the line's points and checks its ends docked on the shapes, and whose tab names carry their counts;
2. the playground models — the la-gram shop (ArchiMate 4), ArchiSurance and ArchiMetal (ArchiMate 3.2), BPMN,
   LeanIX, Backstage, Structurizr (C4) and two PlantUML (UML) models — each generated with its language's pack, and
   each site link-checked: every internal link, icon and script opens a file, every fragment has its `id`, no page
   has an `id` twice (ArchiMetal: 1,417 pages, 69,583 links, generated in 3.2 s);
3. each page opened in Chrome from disk, with no script error: the views of the shop, ArchiSurance and BPMN, an
   element, the index, the graph with D3 and with Cytoscape.js, SPARQL (ArchiMetal's 45,626 statements loaded in
   under 0.2 s) and RDF.

The model tree, the header's menus, the icons from meta.linked.archi and the diagram's zoom and pan (also
2026-11-25) were verified with `NotationTest` (a type's icon: its published picture, else its glyph; a
relationship's line, drawn character for character as la-gram draws it; the tree's data; every page with the tree's panel and the menus; no icon copied into the site), the
playground sites link-checked again, and Chrome driving a view's diagram: five wheel steps zoom to 246%, a drag
pans it and opens nothing, the page's view is selected in the tree and the concepts it draws are marked.

The la-gram renderer work of 2026-12-05 was verified with:

1. `LaGramRendererTest`: a drawing's links and fragments on its page; a view's page with the drawer's drawing, every
   view with a layout drawn for every context; a view drawn of nothing, its shapes listed; and, where Chrome or
   Chromium is found, la-gram's renderer drawing a view, each shape and line opening its page, once as usual and
   once without Chrome's sandbox. With `SubjectScanTest` and `HtmlPageGeneratorTest`, which hold the subject scan to
   the results and order of the query it replaced: 41 tests;
2. the sample models' sites generated before and after the subject scan and the data pages' change: the same pages,
   blank-node labels aside;
3. the container image on ArchiSurance with a network and without one: the same 49 drawings, byte for byte, and no
   warning; VIO Group, the BPMN, UML and ArchiMate samples without one; as root and as another user;
4. the notation pack refreshed from linked-archi-meta: the six samples' sites unchanged with either renderer.

The work of 2026-12-23 on a metamodel of your own was verified with:

1. `NotationBasedOnTest`, the cases of the kernel's `notation-based-on.test.ts`: a descriptor based on another, its
   values taken one by one with the nearest first, the active set's descriptor standing in for the one named, a ring
   of descriptors, one based on a descriptor that is not loaded, a relationship's look, the picture, the glyph's
   place, a shape taken whole, other figures and label expressions: 18 tests;
2. `CustomMetamodelTest`, which runs `generate` on a short model and its metamodel's folder, adapted from
   Linked.Archi Meta's Cloud Platform example, in `src/test/resources/custom-metamodel/`: the folder read and the
   model in it left out; the types' names and groups; the tree with nothing unclassified; the icons copied and linked
   relative to each page; no `src` or `href` under the metamodel's address on any page; the *Presentation* list with
   the metamodel's two contexts, each drawn with its notation set; the warning without the folder; exit code 2 for a
   folder that cannot be used; a drawing's links to a folder's images turned into the site's copies, and an image the
   folder lacks left out, however its address is spelled, with other links kept; a run into an earlier site copying
   the images again, without following a symbolic link; a copy of the folder without one glyph, with a taxonomy file
   named with two dots, an image named as ArchiMate's glyph, two own icons (one of them missing), a picture at the
   top left in a file whose extension is in capitals, four missing pictures whose addresses are spelled as a browser
   also reads them, and colours that are `url(…)` of another document, written plainly or with a CSS escape, drawn by
   each renderer with the metamodel in its files and joined into one file: the picture in every drawing, the first
   included, nothing the folder lacks asked for, and the addresses not shown listed once; and, where Chrome or
   Chromium is found, la-gram's renderer drawing the view with the folder's labels and the site's copy of its glyph:
   19 tests;
3. `MetamodelFoldersTest`: an extension's manifest not chosen for a model that uses only the language it extends,
   from one folder or from two; a declared manifest not bringing in another of its namespace; backups and compressed
   files left out and a file's format told by its last extension; symbolic links left out with a warning; SVGs that
   could run a script left out with a warning, among them one with a style sheet instruction in its DOCTYPE and one
   with XSLT, and well-formed ones kept; a metamodel kept in one file claiming its base; an address under a folder's
   metamodel matched as a browser and a server read it, in eighteen spellings, doubled slashes and an ideographic
   full stop among them, and a host written as an IPv4 address in seven, a part with a sign read as a name; an
   address the reading cannot take, such as a host too long for IDN, not stopping the run; a folder given twice
   refused, and two folders with one document named by the IRI as written; a folder inside another folder given
   refused, the first of several named in the order given, one beside it read, and a mistyped path or a file inside a
   folder given reported for what it is: 9 tests;
4. `MainCommandTest`: `generate --help` and `generate --version` exiting with 0: 2 tests;
5. `NotationTest`, one test more: a colour that is `url(…)` of another document, or has a backslash, not drawn, also
   when a long run of spaces follows `url(` or a no-break space stands before its `#`, and a `url(#…)` of the
   drawing's own definitions, quoted or not, drawn;
6. the 45 tests there were before: 94 in all, under JDK 25.

The libraries raised for 0.4.1 were checked with the 94 tests; Grype on the jar, with no match left; the six samples,
one of them also compressed with gzip and with zstd, and the test folder of a metamodel of your own, with each
renderer, writing the same sites as 0.4.0; and RDF4J's code that uses Jackson and Apache HttpClient, run on the new
versions, a SPARQL query to a local endpoint among it.

The work of 2026-12-25 was verified with:

1. `SiteLinksTest`: a site with resources that cannot have a page and with a vocabulary of the model's own. Every link
   of its pages, tree, graph and data files opens a file, and the names without a page are shown without a link: 6
   tests. Two more in `PagePathsTest` cover the address of a page and the resources without one;
2. `ModelFileTest`: the format of a model file and its text, compressed or not: 2 tests. One more in
   `LaGramRendererTest`: la-gram's renderer draws a model compressed with gzip or zstd as it draws the same model
   uncompressed;
3. the 94 tests there were before: 105 in all, under JDK 25;
4. the sites of the six sample models, with no broken link in them, where 0.4.1 left 1,303, of which 1,214 in
   ArchiSurance and 89 in VIO Group. The sites have the same files and drawings as before;
5. VIO Group's index, tree, graph, SPARQL and RDF pages and an element's page in Chrome, with no script error;
6. the sample sites before and after the refresh of the notation pack, with either renderer: the same, blank-node
   labels aside. The pack's Turtle files are the ones that meta.linked.archi serves.

The work of 2026-12-26 was verified with:

1. `ModelFileTest` and `MainCommandTest`, one test more in each: a ZIP archive is recognised by its first bytes,
   whatever the file is called, and a model in one stops the run with exit code 2 and a message, with nothing written;
2. the 105 tests there were before: 107 in all, under JDK 25;
3. the built jar on a sample model. In a ZIP archive, the model is refused with either renderer. As a plain file, and
   compressed with gzip or zstd, it gives the same site as 0.4.2, and Java prints no warning for zstd;
4. the sites of the six sample models: the same as 0.4.2's, blank-node labels aside.

The work of 2026-12-30 on annotation layers and la-gram's canvas 0.7.0 was verified with:

1. `AnnotationLayersTest`: the order and the names of a view's layers; a page's tick boxes, with `--show-annotations`
   and without it; a view that holds nothing but annotations, and one that no layer has anything in; the layers as the
   built-in renderer draws them; and, where Chrome or Chromium is found, a view's page used in it. For every
   combination of the view's layers, in two presentations, *Download SVG* saves the drawing that la-gram makes for
   these layers. The browser remembers the layers, a link to an annotation shows its layer, and another presentation
   keeps the layers that are shown: 13 tests;
2. one test more in `LaGramRendererTest`, for an element drawn as its icon. `CustomMetamodelTest` now also checks that a
   type based on one of ArchiMate's has the colour and the icon of that type in every presentation;
3. `RecordedRoutesTest`, for the lines of the built-in renderer: a route recorded from outline to outline, an end inside
   a shape, at a rounded corner and on another line, and bends alone: 6 tests;
4. the 107 tests there were before: 127 in all, under JDK 25;
5. random models with up to four layers in a view, and six models that were each made for one case: 4,112 combinations
   of layers and presentations, in which a page shows the same as la-gram's own drawing, and 2,055 in which it shows the
   same as the built-in renderer's own. Models with a note or a line in another layer than the one it belongs to, which
   core-vis does not allow, show all parts, but an annotation can lie above another one that la-gram draws on top;
6. a view's page in Chrome 159, Firefox 155 and WebKit 26.6: the tick boxes, another view, reloading, going back,
   another presentation, *Download SVG*, links to hidden annotations, full screen, the site opened from disk, and the
   page without JavaScript;
7. the sites of the six sample models, made with 0.4.3 and with this version: 58 of the 79 drawings differ, as the
   [changelog](../CHANGELOG.md) describes. The other pages and data files are the same, blank-node labels aside, and no
   link is broken;
8. Santa's Workshop, the seventh sample model, given with its metamodel's folder. Its five views in the six
   presentations show the same as la-gram's own drawing in all 144 combinations of layers. Its views were used in
   Chrome, Firefox and WebKit, and none of the 7,781 links between its pages is broken;
9. the lines of the sample models, drawn by the built-in renderer and by la-gram's: 620 of the 627 lines run through the
   same points to within one unit, and the other 7 to within three. Before the change, 69 did.

The renderer built on 2027-01-01 from the released packages, la-gram-canvas 0.7.0 on kernel 0.1.19, was verified with:

1. the 132 tests there are now, under JDK 25;
2. the sites of the seven sample models, made with the renderer built on 2026-12-30 from la-gram's `main` and with this
   one: all 84 drawings are the same, and so are the other pages and data files, blank-node labels aside. No link is
   broken;
3. the checks of 2026-12-30 that use la-gram's drawings, run again with the same results: the 4,112 combinations of
   layers and presentations, Santa's Workshop's 144, a view's page in Chrome 159, Firefox 155 and WebKit 26.6, and the
   58 of the 79 drawings that differ from 0.4.3's;
4. a second run of `scripts/la-gram-renderer/build.sh`, which gave the same files.

The glyph and the name of a shape as la-gram 0.7.0 draws them, in the built-in renderer (2027-01-02), were verified
with:

1. `NotationLayoutTest`: the glyph in a corner and in the cut corner of an octagon; a name that is cut short; the lines
   of its name that a shape holds; a name between the sides of a parallelogram, a hexagon and an ellipse; a name in an
   octagon; and a view with an octagon and with a junction that has its name under it: 8 tests;
2. the 132 tests there were before, one of them with the glyph's new size: 140 in all, under JDK 25;
3. the 84 drawings of the seven sample models, made by the built-in renderer and by la-gram's and compared shape by
   shape: the body, the glyph's place and size, and the name's lines, place, font and colour. Of the 1,226 shapes,
   1,195 are drawn the same, where 324 were before the change. Of the other 31, 12 differ by how Java measures a name,
   and 19, all in Santa's Workshop, by a highlight, which the built-in renderer does not draw. Every drawing has the
   size of la-gram's;
4. the sites of the seven sample models, made with the built-in renderer before the change and after it. Only the
   drawings differ, and none of their 627 lines does. The other pages and data files are the same, but for those that
   differ between any two runs.

An element that is drawn as its glyph alone as la-gram 0.7.0 draws it, in the built-in renderer (2027-01-02), was
verified with:

1. `GlyphTest`: what each of the 104 glyphs that the jar carries paints, against what la-gram measures in Chrome
   (`src/test/resources/notation/glyphs-painted-in-chrome.tsv`): every edge is within a pixel of the 320, and 102
   glyphs are measured the same; a line's width, caps and joins; a transform, a mask and the view box; a glyph that is
   not measured; a glyph that would take long to draw; text that is not a glyph's; a glyph's insides; the glyph as an
   icon; where a glyph's text is read from; and a view with four elements drawn as their glyphs: 13 tests;
2. the 140 tests there were before: 153 in all, under JDK 25;
3. two models made for this check, one with the 42 element types of ArchiMate 4 that have a glyph and one with the 60
   of ArchiMate 3. Each has a view with every type drawn as its glyph, and a view with 14 looks: a wide, a tall and a
   small box, a fill, a gradient from the top and from the left, the name in the middle, at the top left, and under
   the box at the right and at the left, a glyph colour, a picture of the placement's own, a font, and a long name. The
   four drawings were made by the built-in renderer and by la-gram's, and compared shape by shape: the place, the size
   and the scale of the two images, the part of the view box that they are drawn from, the fill and the gradient of the
   insides, the name, and the drawing's size. All 130 shapes are drawn the same, the part of the view box to within a
   unit. Pictures of the drawings, taken in Chrome, are the same pixel for pixel for the two views of looks. For the
   two views of types they differ only at the four *process* glyphs;
4. the 84 drawings of the seven sample models, in which no element is drawn as its glyph alone: none has changed.

The container image's font cache (2027-01-02) was verified with:

1. the image built for `linux/arm64`, and for `linux/amd64` under emulation. As a user other than root, Fontconfig's
   `fc-list` prints no error in either. In the `linux/arm64` image, Fontconfig finds the cache of each of the five font
   folders valid;
2. the `linux/arm64` image, run with no network as root and as user 1001. The built-in renderer draws the test model
   `src/test/resources/annotation-layers/shop.ttl` and Santa's Workshop, and la-gram's renderer draws the Acme shop
   and Santa's Workshop. No run prints anything besides rdf2docs' own messages. The image of `0.5.1` prints
   *Fontconfig error: No writable cache directories* five times in each of the built-in renderer's runs as user
   1001. Every drawing is the same, byte for byte, as the one that the image of `0.5.1` makes;
3. the image's step of `ci.yml`, run by hand. It passes on that image. It fails on an image whose cache was written
   while the font folders' times had fractions of a second, and on an image in which Chromium is not found. The
   step's earlier check did not notice the second, because it counted the built-in renderer's drawings as
   la-gram's.

`--ai-context` and `--html-pages` without a value, and a run that is stopped while Chrome draws (2027-01-02), were
verified with:

1. three tests, each of which fails without the change: the two options without a value, with `=true` and with `=false`
   (`MainCommandTest`); and what is left of Chrome after a run that is stopped, and after a run whose Chrome does not
   start (`LaGramRendererTest`). With the 153 tests there were before, 156 in all, under JDK 25;
2. 60 runs on Santa's Workshop with Chrome 159 on macOS, each stopped after a random time with SIGTERM, SIGINT or
   SIGHUP. In 24 of them Chrome got the signal as well as Java, as it does after Ctrl+C in a terminal. 44 were stopped
   while Chrome ran, and no process of Chrome and no profile was left. In the same check, 14 runs of `0.5.2` were
   stopped while Chrome ran. All of them left the profile behind, and Chrome ran on after the 5 in which only Java got
   the signal;
3. 600 more of these runs, each stopped within 0.2 seconds of the moment when Chrome is started. No process of Chrome
   was left. In 6 of them the profile's folder stayed, with no file in it;
4. 18 runs in the container image, as root and as user 1001. A signal to Java stopped 17 of them while Chromium ran and
   one just before it ran. Nothing was left there either;
5. the sites of the seven sample models, made by `0.5.2` and with the change. All 84 drawings are the same, and so are
   the other pages and data files, except those that differ between any two runs.

The links and the hidden files of a metamodel of your own, the message of a run without a network, and the release
script's edit of this page (2027-01-02) were verified with:

1. five new tests: which IRIs belong to a folder's metamodel, and the warning about a hidden file
   (`MetamodelFoldersTest`); the results on the SPARQL page, read in Chrome (`CustomMetamodelTest`); and two threads that
   find out together that meta.linked.archi does not answer, and an address that is not a valid URI (`PublishedTest`).
   The test metamodel has a document for its viewpoints now, and its view conforms to one of them, so the tests on that
   view's page check the viewpoint as well. With the 156 tests there were before, 161 in all, under JDK 25;
2. two new tests of the release script, and the one on a whole release, which now reads this page afterwards: 36 tests
   of the scripts in all;
3. the sites of the seven sample models, made by `0.5.3` and with the changes, with la-gram's renderer and with the
   built-in one. None of the 168 drawings has changed. The SPARQL page's script differs in every site. The metamodel of
   Santa's Workshop is given as a folder: on the pages of its five views the viewpoint is text now, and the data that
   its SPARQL page reads says which IRIs are not linked. Otherwise only those files differ that differ between any two
   runs;
4. the SPARQL page of Santa's Workshop in Chrome 159: a type and a viewpoint of its metamodel were links with `0.5.3`,
   and none is one now;
5. the metamodel of Santa's Workshop with a hidden document, a hidden folder that has a document, and the files that Git
   and macOS keep: the run names the first two;
6. six runs on the VIO sample in the container image without a network. Each says once that meta.linked.archi cannot be
   reached, where `0.5.3` says it three times.

## Sources of truth

Use these files when behavior and documentation disagree:

| Topic | Source |
|---|---|
| Dependency and toolchain versions | `build.gradle.kts`, `gradle.properties` |
| HTML generation and failure handling | `src/main/kotlin/archi/linked/rdf2docs/HtmlPageGenerator.kt` |
| AI context partitioning and ordering | `src/main/kotlin/archi/linked/rdf2docs/AiContextGenerator.kt` |
| Statistics and CLI orchestration | `src/main/kotlin/archi/linked/rdf2docs/GenerateCommand.kt`, `GenerationStats.kt` |
| RDF4J service registration | `src/main/resources/META-INF/services/` |
| The notation: lookup, geometry, drawing | `src/main/kotlin/archi/linked/rdf2docs/notation/` |
| The notation pack | `src/main/resources/notation/`, refreshed by `scripts/sync-notation.sh` |
| The graph, SPARQL and RDF pages | `GraphPageGenerator.kt`, `DataPagesGenerator.kt`, `src/main/resources/site/js/` |
| The model tree and the header | `TreeDataGenerator.kt`, `PageLayout.kt`, `src/main/resources/site/js/tree.js` |
| The diagram's zoom and pan | `packages/diagram-viewport/diagram-viewport.js`, `src/main/resources/site/js/diagram.js` |
| The annotation layers | `src/main/kotlin/archi/linked/rdf2docs/notation/AnnotationLayers.kt` (which a view has), `scripts/la-gram-renderer/layers.ts` (in one drawing), `src/main/resources/site/js/diagram.js` (shown and hidden) |
| la-gram's renderer: the run | `src/main/kotlin/archi/linked/rdf2docs/LaGramRenderer.kt` |
| la-gram's renderer: the page | `scripts/la-gram-renderer/renderer.ts` and `layers.ts`, built into `src/main/resources/lagram/` by `scripts/la-gram-renderer/build.sh` |
| A metamodel of your own (`--metamodels`) | `src/main/kotlin/archi/linked/rdf2docs/notation/MetamodelFolders.kt`, `SiteAssets.kt` (`SiteIcons`) |
| The container image | `Dockerfile`, `docker/rdf2docs` |
| User-facing output contracts | `docs/02-output-format.md` |
