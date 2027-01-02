# rdf2docs

Generates architecture documentation from [Linked.Archi](https://meta.linked.archi/) models in RDF: a static site
with a page at the IRI of every element, relationship and view, the views drawn in their notation, and an AI
context document. It runs from the command line, in a container and in CI, so a model kept in a repository is
documented at every push.

**Demo:** [linked-archi.github.io/rdf2docs](https://linked-archi.github.io/rdf2docs/), the documentation of the
[sample models](https://github.com/linked-archi/sample-models).

## Features

1. **AI Context Document**: Generates a Markdown document optimized for AI chatbot agents to answer architectural questions with concrete IRI references
2. **HTML Pages**: Generates a static HTML page at the IRI of each resource in the graph, so that the site,
   served at the base IRI, answers the IRIs themselves
3. **Diagrams in their notation**: each view drawn by la-gram's own renderer, as la-gram draws it, in its
   language's visual notation — shapes, colours, badges, line styles and end decorations, from the Linked.Archi
   notation of ArchiMate 3.2 and 4, BPMN, C4, UML, LeanIX, Backstage or Basic — with the view's own look over it,
   and a switch between the language's presentation contexts; the model's annotation layers, such as the notes of a
   review, shown and hidden one by one; zoomed with the wheel or a pinch and panned by dragging. The renderer runs in
   headless Chrome or Chromium; where there is none, rdf2docs' built-in renderer draws the views
4. **The model tree**: on the left of every page, the model as la-gram's Model Explorer shows it — views,
   elements and relationships by type, or in the model's own folders
5. **Graph**: the architecture as a graph, drawn by D3 with its forces on sliders or by Cytoscape.js with each node
   its notation's figure; filtered by element type, relationship type, model and folder
6. **SPARQL**: queries over the whole model, run in the page, the results linked to the pages of what they name
7. **RDF**: the whole model as TriG, a section per named graph, filtered by graph and searched
8. **A metamodel of your own**: a model on a metamodel rdf2docs does not carry, such as one that is not published,
   documented from the metamodel's files given as a folder (`--metamodels`): its type names, groups, icons and
   presentation contexts on the pages, and its notation in the drawings

The site works served over HTTP and opened straight from disk: its libraries are part of it. The notation's icons,
glyphs and pictures are shown where meta.linked.archi publishes them, at their IRIs; none is copied into the site,
except the images of a `--metamodels` folder.
A type's icon is its published picture, else its glyph, else none; a relationship type's, else its whole line drawn
from its notation, with its end decorations.

## Quick start

With Docker — the image has Java, rdf2docs and the Chromium la-gram's renderer draws in:

```bash
curl -fsSLO https://raw.githubusercontent.com/linked-archi/sample-models/main/archimate4/acme-shop/acme-shop.ttl
docker run --rm -v "$PWD:/work" -w /work ghcr.io/linked-archi/rdf2docs:0.5 \
  rdf2docs generate --input acme-shop.ttl --output-dir site --base https://example.org/acme/shop/
```

Open `site/html/index.html`. With Java 25, and Chrome or Chromium for the drawings, the jar attached to each
[release](https://github.com/linked-archi/rdf2docs/releases) does the same:

```bash
java -jar rdf2docs-0.5.3-all.jar generate --input acme-shop.ttl --output-dir site --base https://example.org/acme/shop/
```

Each release from 0.4.2 on also has the jar's checksum, so that you can
[check the download](docs/03-devops.md#checking-a-download).

## In a pipeline

[`ci/`](ci/) has a GitHub Actions workflow and a GitLab CI job that publish the documentation of a model kept in a
repository on GitHub or GitLab Pages, at every push: copy one, name the model file and its base IRI. Any other CI
runs the image the same way.

## Usage

```bash
rdf2docs generate --input model.ttl --output-dir output --base https://example.org/la/
```

### Options

- `-i, --input`: Input RDF file (Turtle or TriG format, which may be compressed with gzip or zstd)
- `-o, --output-dir`: Output directory for generated files
- `--base`: Base IRI of the graph
- `--ai-context`: Generate AI context document (default: true)
- `--html-pages`: Generate HTML pages (default: true)
- `--presentation-context`: The presentation context the diagrams open in, such as `ArchitectContext` (default:
  the language's own notation)
- `--show-annotations`: Open the views with their annotation layers shown (default: hidden, with a tick box for each
  layer)
- `--renderer`: What draws the views: `la-gram`, la-gram's own renderer in headless Chrome or Chromium (default),
  or `built-in`
- `--chrome`: The Chrome or Chromium la-gram's renderer runs in (default: `CHROME_PATH`, else where Chrome or
  Chromium is usually installed)
- `--graph-config`: YAML file for the graph page: the types hidden at first, and the groups of its type filter
- `--metamodels`: A folder with the files of a metamodel rdf2docs does not carry, such as one that is not
  published; once for each folder

All options: [CLI usage](docs/00-cli.md).

## Output

### AI Context Document (`ai-context.md`)

One Markdown document per model, indexed from `ai-context.md`, so each one fits in a context window.
A resource's model is read from its `arch:inModel`, else from the namespace its IRI is in. A single-model
graph is written as one file with no index. Each document contains:

- Instructions for AI assistants on how to use the information
- The **Model**
- A **Views** section listing each view with its contained elements and external links
- **Elements** grouped by their specific type
- **Relationships**, named by their endpoints when they carry no label of their own
- The model's **Documentation** sections, quoted

### HTML Pages (`html/`)

Laid out as the IRI Minting guide has it,
[*Static publishing*](https://meta.linked.archi/docs/guide/iri-minting/#static-publishing):

- One page for each element, relationship, view, model, documentation section and provenance record, at its
  IRI relative to `--base`, with a `facts.ttl` beside it; each concept shown with its type's icon
- A shape is a fragment of its view's page: the diagram is in the page as SVG, and `{view}#node-{id}` opens
  the page at the node
- A part of a resource, such as a property pair or a tag, is shown on its owner's page
- `index.html` listing the resources by folder or by type, in their language's groups (a layer, a domain), each
  group collapsible
- On every page, a header with the Index, Graph, SPARQL and RDF pages and the *Models* and *Folders* menus; on the
  index and the resources' pages, the model tree on the left
- `graph.html`, `sparql.html` and `rdf.html`, and `model.trig`, the whole graph
- `_assets/`: the pages' scripts, the libraries, the data the pages read, and the images of the `--metamodels`
  folders

To look at it, open `html/index.html`, or serve `html/` — `jwebserver -d "$PWD/output/html"` comes with the JDK.

## Examples

```bash
# The site and the AI context, the diagrams opening for architects
rdf2docs generate -i model.trig -o output --base https://example.org/la/ --presentation-context ArchitectContext

# The AI context only
rdf2docs generate -i model.ttl -o output --base https://example.org/ --html-pages=false
```

`playground/run-sample.sh` documents the [sample models](https://github.com/linked-archi/sample-models) into
`playground/out/`, downloading them on first use: ArchiMate 4 and 3.2, BPMN and UML models, Santa's Workshop, which
has a metamodel of its own and annotation layers, and two case studies, ArchiSurance and VIO Group, that join several
languages in one graph.

## Build from source

Requires JDK 25: RDF4J 6.x is compiled for it. See [Build and DevOps](docs/03-devops.md) if Gradle cannot find
your JDK.

```bash
./gradlew shadowJar          # build/libs/rdf2docs-<version>-all.jar
./gradlew test
```

The jar carries la-gram's renderer built: a page in `src/main/resources/lagram/`, made from
`@linked.archi/la-gram-canvas` and the Linked.Archi kernel. `scripts/la-gram-renderer/build.sh` builds it again,
with Node 22 or later, when either has a new release ([Build and DevOps](docs/03-devops.md#la-grams-renderer)).

The page's SVG viewport is also a package for browser hosts, `@linked.archi/diagram-viewport` on npm, on a
version line of its own. A tag `diagram-viewport-v<version>` stages that version on npm through GitHub Actions, and
`scripts/release_diagram_viewport.py` makes the tag
([Releasing the viewport package](docs/03-devops.md#releasing-the-viewport-package)). To look at the package as npm
would have it, stage it with Gradle and pack it:

```bash
./gradlew stageDiagramViewport
npm pack ./build/diagram-viewport --pack-destination build
```

## Releasing a version

A release is a tag. Pushing `v<major>.<minor>.<patch>` to GitHub builds the jar at that version, attaches it and its
checksum to a GitHub release, pushes the image `ghcr.io/linked-archi/rdf2docs` tagged `<version>`, `<major>.<minor>`
and `latest`, and republishes the demo site. `scripts/release.py` makes the release commit and the tag.

```bash
scripts/release.py <version>             # shows what the release would change, and changes nothing
scripts/release.py <version> --publish   # commits, pushes main, waits for CI, pushes the tag, watches the release
```

The script dates the changelog's `## Unreleased`, sets the version in `gradle.properties` and on the page about the
current state, and updates it in the examples of the docs and the CI templates.
[Build and DevOps](docs/03-devops.md#making-a-release) has the details.

A sample model needs no release: add it to [sample-models](https://github.com/linked-archi/sample-models) and a
line for it to `playground/samples.txt`, push both, and run the demo by hand (`gh workflow run demo.yml`, or
*Actions → Demo site → Run workflow*). [Build and DevOps](docs/03-devops.md) has the details.

## Documentation

- [Current implementation state](docs/04-current-state.md) — verified behavior, dependencies, resolved issues, limitations, and validation evidence
- [CLI usage](docs/00-cli.md)
- [Architecture and flow](docs/01-architecture.md)
- [Output format reference](docs/02-output-format.md)
- [Features](docs/02-features.md)
- [Build and DevOps](docs/03-devops.md) — building, the container image, releases, and refreshing the notation pack
- [rdf2docs in CI](ci/README.md)
- [Changelog](CHANGELOG.md)

## Licence

Apache License 2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE), which lists what the jar and the sites it
generates carry: D3, Cytoscape.js and Oxigraph, la-gram's renderer with the packages it bundles, and the
Linked.Archi notation (CC BY 4.0).
