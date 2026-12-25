# Build and DevOps

## Build

Requires **JDK 25**, to build and to run: RDF4J 6.x is compiled for Java 25.

Gradle finds the JDK among those installed on the machine but will not download one. If it reports
"No matching toolchain could be found" for a JDK you know is installed in a non-standard location
(Homebrew, for instance), point Gradle at it from your *user* `~/.gradle/gradle.properties`:

```properties
org.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

```bash
./gradlew clean test shadowJar
```

Fat jar output: `build/libs/rdf2docs-<version>-all.jar`. The version is `gradle.properties`' `version`; a release
sets it from its tag (`-Pversion=0.2.0`), and `rdf2docs --version` prints it, read from the jar's manifest.

`./gradlew` downloads Gradle the first time it runs. It stops if the download does not have the SHA-256 checksum in
`gradle/wrapper/gradle-wrapper.properties`. To change Gradle's version, give the checksum of the new version as well,
from [Gradle's list of checksums](https://gradle.org/release-checksums/):

```bash
./gradlew wrapper --gradle-version <version> --gradle-distribution-sha256-sum <checksum>
```

## Run locally

```bash
java -jar build/libs/rdf2docs-0.4.1-all.jar generate \
  --input model.ttl \
  --output-dir output \
  --base https://example.org/la/
```

`playground/run-sample.sh` documents the models of [linked-archi/sample-models](https://github.com/linked-archi/sample-models)
into `playground/out/<name>/`:

```bash
playground/run-sample.sh                     # every sample
playground/run-sample.sh archisurance        # ArchiMate 3.1, BPMN, PlantUML, LeanIX and Backstage in one graph
playground/run-sample.sh vio                 # ArchiMate 3.2, C4, BPMN, LeanIX, Backstage and decisions in one graph
playground/run-sample.sh acme-shop           # ArchiMate 4, drawn in la-gram
playground/run-sample.sh payment-platform    # ArchiMate 3.2, from the ArchiMate Exchange Format
playground/run-sample.sh order-domain        # BPMN, two processes collected as one model's views
playground/run-sample.sh uml-shop            # UML, three PlantUML diagrams sharing their classes
SAMPLE_MODELS=../sample-models playground/run-sample.sh   # from a local checkout
```

`playground/samples.txt` lists the samples: each one's name, file, base IRI, and what the demo's index says of it.
A sample added there is documented by the script and listed by the demo. The script downloads a model into
`playground/models/` the first time (`SAMPLE_MODELS_REF` picks a branch or tag other than `main`). When the
default `java` is older than 25, it runs the Java 25 that macOS's `java_home` finds, and stops with an error when
there is none.

`playground/demo-site.sh` then assembles the demo site from what it generated, into `playground/site/`: a folder
per sample and an index of them, with each one's languages, sources, counts and licence. The demo workflow runs
the two.

The generator accepts Turtle and TriG. A TriG file's named graphs are loaded into the same in-memory repository and
queried together.

## The container image

`ghcr.io/linked-archi/rdf2docs` is Java 25's runtime (Eclipse Temurin) with the jar, run as `rdf2docs`, and
Chromium's headless shell, which la-gram's renderer draws the views in, for `linux/amd64` and `linux/arm64`. It is
built on Debian (`debian:trixie-slim`), which packages Chromium for both; the Java image's own system, Ubuntu,
packages it as a snap, which a container cannot run. Its fonts include Liberation Sans, which has Arial's metrics,
so a name wraps where it does in la-gram. `CHROME_PATH` names the headless shell. It has no entrypoint of its own,
so that a CI job's script runs in its shell. `RDF2DOCS_JAVA_OPTS` passes options to the JVM, such as `-Xmx4g` for a
large model. Each release is tagged with its version (`0.4.1`), its minor version (`0.4`, the latest of its fixes)
and `latest`.

```bash
docker run --rm -v "$PWD:/work" -w /work ghcr.io/linked-archi/rdf2docs:0.4 \
  rdf2docs generate --input model.ttl --output-dir site --base https://example.org/la/
```

On Linux, add `--user "$(id -u):$(id -g)"` so that what it writes is yours rather than root's.

The container sees only the folder mounted at `/work`. A metamodel folder for `--metamodels` must be inside it, and
is named by its path from there:

```bash
docker run --rm -v "$PWD:/work" -w /work ghcr.io/linked-archi/rdf2docs:0.4 \
  rdf2docs generate --input model.ttl --output-dir site --base https://example.org/la/ \
  --metamodels metamodels/cloud-platform
```

It draws without a network: every language it draws is in the kernel or in the notation pack. Chrome runs without
its sandbox in it: as root, as by default, Chrome will not use one, and as another user, Docker's seccomp profile
refuses Chrome the user namespaces its sandbox needs ([Drawing the views](01-architecture.md#drawing-the-views)).

The `Dockerfile` copies a built jar rather than building one, so the image runs the jar the release attaches. By
hand: `./gradlew clean shadowJar && docker build --tag rdf2docs .`.

## Continuous integration and releases

Three GitHub Actions workflows, in `.github/workflows/`:

| Workflow | Runs on | Does |
| --- | --- | --- |
| `ci.yml` | every push to `main`, every pull request | the tests, the jar, and the image built from it, which draws a sample model's views with no network, as root and as the runner's user |
| `release.yml` | a tag `v<major>.<minor>.<patch>` | the jar at the tag's version, attached to a GitHub release with generated notes; the image pushed to GHCR; then the demo site |
| `demo.yml` | each release, and by hand | every sample model's documentation, one folder each, on GitHub Pages |

To release, run `scripts/release.sh` on `main`, with `--dry-run` first to see what it would change:

```bash
scripts/release.sh <version> --dry-run   # preview the changes and checks
scripts/release.sh <version>             # the release commit and its tag, here
scripts/release.sh <version> --push      # ... then push main, wait for its CI run to pass, and push the tag
```

It stops, changing nothing, when the working tree has changes, `main` is behind `origin`, the version is not newer
than the last release's tag or its tag is taken, or the build fails. Otherwise it:

1. turns `## Unreleased` in `CHANGELOG.md` into `## <version> — <date>`, or keeps a heading for the version that is
   there already;
2. sets `version=<version>` in `gradle.properties`. The release builds the jar at the tag's version whatever this
   says, but a build from source between releases reads it;
3. names the version where the README, `ci/`, `docs/00-cli.md` and this page name the last release's: the jar,
   the image tag a release is pinned by, the examples. At a new minor or major version, the image tag the CI
   templates run, `:<major>.<minor>`, becomes the new one too. A patch version leaves it: it is the latest of its
   fixes, so the pipelines that use the templates get the patch at their next run;
4. builds and tests at the version, `./gradlew -Pversion=<version> clean test shadowJar`, and checks that the jar's
   manifest has the version `--version` prints. It needs Java 25; `--skip-build` leaves the build to CI;
5. commits `rdf2docs <version>` and tags it `v<version>`;
6. with `--push`, pushes `main`, waits for CI to pass on it, and pushes the tag. Without `--push`, it says how to
   push them, or undo them. Run with `--push` later, it pushes the tag it made.

To wait for CI it asks GitHub's API, which allows 60 requests an hour without a token; `GH_TOKEN`, if set, raises
that. The release notes are generated from the commits: `gh release edit v<version> --notes-file <file>` replaces
them with the changelog's section.

### Python release helper

`scripts/release.py` needs Python 3.9+, Git and an authenticated GitHub CLI with permission to push `main`
and tags to `origin` on GitHub. Put the release notes under `## Unreleased` in `CHANGELOG.md`.

```bash
scripts/release.py 0.2.0 --dry-run   # preview without changing files or contacting GitHub
scripts/release.py 0.2.0 --publish   # from a clean main checkout with release notes already committed
```

The version must be a stable `major.minor.patch` greater than the current version and existing release tags.
The helper updates the version and the JAR and container examples, moves the notes to a dated release heading,
and opens a fresh `Unreleased` section. It commits those files, pushes `main` and waits for that commit's CI run.
A successful run permits the tag push. It then waits for the release workflow and demo deployment.

To recover after an interrupted run, inspect `git status` and GitHub Actions, commit any prepared files or
fixes, and run:

```bash
scripts/release.py 0.2.0 --publish --resume
```

Resuming requires the version and dated changelog entry to be committed. It reuses a tag only when it points
to the current commit and still checks CI. If the release workflow failed after the tag was pushed, rerun its
failed jobs in GitHub Actions before resuming. Repositories that require pull requests for `main` can merge the
version changes through their normal review process and run `--publish --resume` from the clean `main` checkout.
See `scripts/release.sh --help` for the manual release steps.

### Demo deployment

A sample model needs no release. The demo builds rdf2docs from the revision it runs on and downloads the models
from sample-models' `main`: add the model there, a line for it to `playground/samples.txt` here, push both, and
run the demo by hand. Run by hand, the demo is built from `main`, so it also shows what `main` has that no release
has yet.

Once per repository:

- *Settings → Pages → Source: GitHub Actions*, for the demo site. The demo is published by a release, or by
  `gh workflow run demo.yml` (*Actions → Demo site → Run workflow*).
- A tag rule `v*` under *Settings → Environments → github-pages → Deployment branches and tags*. Pages deploys
  only from `main` until then, and a release deploys the demo from its tag.
- After the first release, the `rdf2docs` package's visibility set to *Public* under the organisation's
  *Packages*, so that anyone can pull the image.

## Documentation in other repositories' pipelines

[`ci/`](../ci/README.md) has the templates a repository holding a model copies to publish its documentation at every
push: a GitHub Actions workflow and a GitLab CI job, each running the image.

## Looking at the site

Open `html/index.html` in a browser: every page, the graph, SPARQL and RDF pages included, works from disk; the
notation's icons come from meta.linked.archi, and a `--metamodels` folder's icons from their copies in the site. To
serve it — at its base IRI, as published — any static server will do; the JDK has one:

```bash
jwebserver -d "$PWD/playground/out/acme-shop/html" -p 8000   # http://localhost:8000/
```

## la-gram's renderer

The jar draws the views with a page it carries, built, in `src/main/resources/lagram/`:

- `renderer.js`, the page's script: `scripts/la-gram-renderer/renderer.ts` bundled with
  `@linked.archi/la-gram-canvas` and `@linked.archi/kernel`, and `index.html`;
- `web_bg.wasm`, Oxigraph's WebAssembly, which the kernel's store runs on;
- `assets/`, the kernel's own copy of the metamodels it bundles, laid out as meta.linked.archi publishes them;
- `VERSIONS`, every package bundled and its version, and `THIRD-PARTY.txt`, their licences.

It is kept in the repository, so that building the jar needs no Node. Build it again after a release of
la-gram-canvas or of the kernel, with Node 22 or later:

```bash
scripts/la-gram-renderer/build.sh                 # la-gram-canvas at the version versions.txt names
scripts/la-gram-renderer/build.sh 0.6.1           # another version, from npm
scripts/la-gram-renderer/build.sh linked.archi-la-gram-canvas-0.6.1.tgz   # a packed build of la-gram's
```

The kernel is the version `scripts/la-gram-renderer/package.json` pins, the one la-gram-canvas names as its peer;
change it there and in its lock (`npm install --package-lock-only`). A packed la-gram-canvas comes from la-gram's
repository: `npm run build:canvas`, then `npm pack ./dist/canvas`.

`LaGramRendererTest` draws a view in the Chrome or Chromium it finds, once as usual and once as a container would
run it, without Chrome's sandbox; where there is neither, those two tests are skipped.

## The notation pack

`src/main/resources/notation/` holds the languages the diagrams, icons and graph are drawn with — their Turtle
files, laid out as `https://meta.linked.archi/` is published, with `packs.txt` listing each language's files. The
built-in renderer and the icons read all of it; la-gram's renderer reads the languages the kernel does not bundle,
and asks meta.linked.archi for nothing more of them. It is a copy of Linked.Archi Meta's files; refresh it rather
than editing it, from the tree [meta-index](https://github.com/linked-archi/meta-index) assembles out of Meta's
module repositories, with every file at its published path. With the repositories its `module-layout.json` names
checked out beside meta-index, and its `.venv` set up as its README says, from rdf2docs:

```bash
T=$(mktemp -d)
(cd /path/to/meta-index && .venv/bin/python build.py lock "$T/site.lock.json" \
  && .venv/bin/python build.py prepare "$T/site.lock.json" "$T/meta")
scripts/sync-notation.sh "$T/meta/tree"
```

For each language it copies the manifest, the ontology, the notation, the presentation contexts and the taxonomy;
for the core, `core-onto`, `core-vis-onto` and `core-notation`. A language added to the script is loaded for a
model whose IRIs are under `https://meta.linked.archi/{language}/`.

No icon of the notation pack is copied: the pages show the notation's glyphs, pictures and decoration symbols at
their IRIs, where meta.linked.archi publishes them. Only the images of a `--metamodels` folder are copied, into the
site. A run asks whether each picture and glyph is served, leaving out one that is not, and the built-in renderer
reads the decoration symbols there to draw the lines' ends; la-gram's renderer draws the ends with the canvas's own
geometry ([Current state](04-current-state.md#la-grams-renderer)).
Without a network, a run links the pictures unchecked, the built-in renderer draws the ends from their built-in
geometry, and the pages show no icons until they are online.

## The libraries the pages carry

`src/main/resources/site/vendor/` holds D3 7.9.0, Cytoscape.js 3.34.3 and Oxigraph 0.5.11, with their licences in
`LICENSES.md`. Oxigraph's web build is an ES module that fetches its `.wasm` file, neither of which loads in a page
opened from disk; it is kept as a classic script, its exports `window.oxigraph`, and its WebAssembly as base64 in
`oxigraph-0.5.11-wasm.js`. To update it, take `web.js` and `web_bg.wasm` from the `oxigraph` npm package, drop the
`export` keywords and the `import.meta.url` default (the page passes the bytes to `initSync`), and set
`window.oxigraph` to its exports, as `LICENSES.md` describes.
