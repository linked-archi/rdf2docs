# CLI usage

The CLI is implemented using **Picocli**.

## Command structure

```
rdf2docs generate [options]
```

## Global help

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar --help
java -jar build/libs/rdf2docs-0.5.3-all.jar --version
java -jar build/libs/rdf2docs-0.5.3-all.jar generate --help
```

In the container image the same command is `rdf2docs`: `docker run --rm ghcr.io/linked-archi/rdf2docs rdf2docs --help`.

## `generate` command

Loads an RDF file into an in-memory repository and generates an AI context Markdown document and/or static HTML pages.

### Required options

| Option | Description |
|---|---|
| `-i, --input <file>` | Input RDF file (Turtle `.ttl` or TriG `.trig`). Format is inferred from the file extension. The file may be compressed with gzip or zstd: `model.trig.gz`, `model.trig.zst`. A ZIP archive is refused: unpack it first. |
| `-o, --output-dir <dir>` | Output directory. Created if it does not exist. |
| `--base <iri>` | Base IRI of the graph. Used to scope index queries and resolve relative links in HTML pages. |

### Optional options

| Option | Default | Description |
|---|---:|---|
| `--ai-context` | `true` | Generate `ai-context.md` in the output directory. A graph holding more than one model is written as one document per model under `ai-context/`, with `ai-context.md` as the index. |
| `--html-pages` | `true` | Generate `html/index.html` and per-IRI HTML pages in `html/` under the output directory. |
| `--model-id <id>` | — | Model identifier, joined to `--base` with a `/`: the generator then reads only the IRIs under `{base}/{id}`. A converted model's namespace is `{base}{notation}/{modelId}/`, so `--base https://example.org/la/model --model-id payment-platform` reads the ArchiMate model `payment-platform`. |
| `--html-base-url <url>` | — | Base URL where HTML pages are served. Used to generate data model links in the AI context document. Served at the base IRI, it is the base IRI. |
| `--graph-config <file>` | — | YAML file for the graph page: the element types whose nodes start hidden (`excludedNodeTypes`) — relationships are the graph's edges, and every relationship type starts shown — and the groups of its type filter (`filterGroups`), in place of the groups of the types' languages. `playground/config/graph-config.yml` is an example. |
| `--presentation-context <context>` | *(the language's notation)* | The presentation context the diagrams are drawn for when a page opens: the IRI of one of the model's languages' contexts, its local name or its name, case aside — `ArchitectContext`, `Architect`, `https://meta.linked.archi/archimate4/presentation-contexts#ArchitectContext`. A view page offers the others in its *Presentation* list. A name that matches none is reported, and the language's notation is used. |
| `--show-annotations` | *(off)* | Opens every view with its annotation layers shown: the notes, shapes, lines and highlights that the model keeps over its diagrams (`arch-vis:Overlay`). Without the option, a view opens without them, and the reader shows each layer with a tick box. A view that holds nothing but annotations always opens with them. The option decides only what is shown at first: a site holds the annotations either way ([Annotation layers](02-output-format.md#annotation-layers)). |
| `--renderer <name>` | `la-gram` | What draws the views. `la-gram`: la-gram's own renderer, run in headless Chrome or Chromium, so that a view looks as la-gram draws it ([Drawing the views](01-architecture.md#drawing-the-views)). `built-in`: rdf2docs' port of la-gram's notation, in the JVM. When no Chrome or Chromium is found, the default warns and draws with `built-in`; `--renderer la-gram` given by name stops with an error. |
| `--chrome <path>` | *(`CHROME_PATH`, else found)* | The Chrome or Chromium la-gram's renderer runs in. Without it: `CHROME_PATH`; then Google Chrome or Chromium in macOS's Applications; then, on the `PATH`, `google-chrome`, `google-chrome-stable`, `chromium`, `chromium-browser`, `chrome`, `chromium-headless-shell` or `chrome-headless-shell`. |
| `--metamodels <folder>` | — | A folder with the files of a metamodel rdf2docs does not carry, such as one that is not published. Give the option once for each folder. rdf2docs reads every Turtle, TriG and N-Triples file and every image in the folder and its subfolders, as la-gram reads a folder given to *Upload metamodel or asset files…*, and leaves out a file that describes a model rather than a metamodel and, with a warning, a `.jsonld`, `.rdf`, `.owl` or `.nq` file, which la-gram also reads, a hidden file or folder, a symbolic link and an SVG that could run a script. The site then shows the metamodel's names, groups, icons and presentation contexts, and draws the views in its notation. Its icons are copied into the site and its IRIs are shown without a link, so no page asks for anything from the address the metamodel would be published at ([A metamodel of your own](01-architecture.md#a-metamodel-of-your-own)). |
| `--ns-core <iri>` | `https://meta.linked.archi/core#` | Linked.Archi core namespace (`arch:Element`, `arch:View`, `arch:Folder`, etc.). |
| `--ns-core-vis <iri>` | `https://meta.linked.archi/core-vis#` | Linked.Archi core-vis namespace (`archvis:ArchNode`, `archvis:view`, `archvis:archElement`, etc.). |
| `--ns-archimate <iri>` | `https://meta.linked.archi/archimate#` | ArchiMate element type namespace. |
| `--ns-vocab <iri>` | *(ns-core)* | Vocabulary namespace for `archiUrl` and custom predicates (e.g. `https://example.org/vocab#`). Falls back to `--ns-core` if not set. |

### Environment

| Variable | Description |
|---|---|
| `CHROME_PATH` | The Chrome or Chromium la-gram's renderer runs in, when `--chrome` does not name one. The container image sets it to its Chromium. |

### Boolean option behaviour

`--ai-context`, `--html-pages` and `--show-annotations` turn something on or off. Without a value, the option turns it
on. To turn it off, write `=false`:

```bash
--ai-context          # on, the same as --ai-context=true
--html-pages=false    # off
```

Write the value with `=`. After a space, as in `--html-pages false`, it is refused as an unknown argument.

## Examples

### Generate both outputs

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input         model.ttl \
  --output-dir    output \
  --base          https://example.org/la/ \
  --ns-vocab      https://example.org/vocab#
```

### With custom namespaces

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input         model.ttl \
  --output-dir    output \
  --base          https://example.org/la/ \
  --html-base-url https://example.org/la/ \
  --ns-vocab      https://example.org/vocab# \
  --ns-core       https://meta.linked.archi/core# \
  --ns-core-vis   https://meta.linked.archi/core-vis# \
  --ns-archimate  https://meta.linked.archi/archimate#
```

### Diagrams for one audience

`acme-shop.ttl` is a [sample model](https://github.com/linked-archi/sample-models/tree/main/archimate4/acme-shop).

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input                acme-shop.ttl \
  --output-dir           output \
  --base                 https://example.org/acme/shop/ \
  --presentation-context ArchitectContext
```

### Drawn without Chrome

The views drawn by the built-in renderer, in the JVM, where no Chrome or Chromium may run:

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input model.ttl \
  --output-dir output \
  --base https://example.org/la/ \
  --renderer built-in
```

### A model on a metamodel of your own

`metamodels/cloud-platform/` holds the files of a metamodel that is not published: its manifest, ontology,
taxonomy, notation sets, presentation contexts and icons. The model declares the metamodel with
`arch:modelConformsToMetamodel`.

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input      payment-platform.ttl \
  --output-dir output \
  --base       https://example.org/payments \
  --metamodels metamodels/cloud-platform
```

The same folder can be given to la-gram's *Upload metamodel or asset files…*. The test fixture
`src/test/resources/custom-metamodel/cloudplatform/` is such a folder, with a model kept in it.

### AI context only

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input model.ttl \
  --output-dir output \
  --base https://example.org/la/ \
  --html-pages=false
```

### HTML pages only

```bash
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
  --input model.ttl \
  --output-dir output \
  --base https://example.org/la/ \
  --ai-context=false
```

## Exit codes

- `0`: success.
- `2`: an option is unknown or missing, an option's value cannot be read as its type (such as `--ai-context=maybe`),
  the `--input` file is a ZIP archive, or a `--metamodels` folder cannot be used: there is no such folder, the path is
  a file, one of its documents does not parse, the folder is given twice or is inside another folder given, or two
  folders hold the same document. The error names the path, and nothing is written.
- `1`: any other failure: a missing input file, a value rdf2docs rejects (such as `--renderer foo`), an RDF parse
  error in the input, or la-gram's renderer stopped (Chrome did not start or stopped, or its page said nothing for
  two minutes), with the last lines of Chrome's log.
