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
java -jar build/libs/rdf2docs-0.5.3-all.jar generate \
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
playground/run-sample.sh santa-workshop      # ArchiMate 4 with a metamodel of the model's own, and annotation layers
playground/run-sample.sh acme-shop           # ArchiMate 4, drawn in la-gram
playground/run-sample.sh payment-platform    # ArchiMate 3.2, from the ArchiMate Exchange Format
playground/run-sample.sh order-domain        # BPMN, two processes collected as one model's views
playground/run-sample.sh uml-shop            # UML, three PlantUML diagrams sharing their classes
SAMPLE_MODELS=../sample-models playground/run-sample.sh   # from a local checkout
```

`playground/samples.txt` lists the samples: each one's name, file, base IRI, what the demo's index says of it, and the
folder of its own metamodel when it has one, which the script gives to rdf2docs with `--metamodels`.
A sample added there is documented by the script and listed by the demo. The script downloads a model and its metamodel
into `playground/models/` the first time (`SAMPLE_MODELS_REF` picks a branch or tag other than `main`). When the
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
so a name wraps where it does in la-gram. It carries Fontconfig's cache of its fonts, which every user can read, so
that a run as a user other than root has no cache to write. `CHROME_PATH` names the headless shell. It has no
entrypoint of its own, so that a CI job's script runs in its shell. `RDF2DOCS_JAVA_OPTS` passes options to the JVM,
such as `-Xmx4g` for a large model. Each release is tagged with its version (`0.5.3`), its minor version (`0.5`,
the latest of its fixes) and `latest`.

```bash
docker run --rm -v "$PWD:/work" -w /work ghcr.io/linked-archi/rdf2docs:0.5 \
  rdf2docs generate --input model.ttl --output-dir site --base https://example.org/la/
```

On Linux, add `--user "$(id -u):$(id -g)"` so that what it writes is yours rather than root's.

The container sees only the folder mounted at `/work`. A metamodel folder for `--metamodels` must be inside it, and
is named by its path from there:

```bash
docker run --rm -v "$PWD:/work" -w /work ghcr.io/linked-archi/rdf2docs:0.5 \
  rdf2docs generate --input model.ttl --output-dir site --base https://example.org/la/ \
  --metamodels metamodels/cloud-platform
```

It draws without a network: every language it draws is in the kernel or in the notation pack. Chrome runs without
its sandbox in it: as root, as by default, Chrome will not use one, and as another user, Docker's seccomp profile
refuses Chrome the user namespaces its sandbox needs ([Drawing the views](01-architecture.md#drawing-the-views)).

The `Dockerfile` copies a built jar rather than building one, so the image runs the jar the release attaches. By
hand: `./gradlew clean shadowJar && docker build --tag rdf2docs .`.

## Continuous integration and releases

Five GitHub Actions workflows, in `.github/workflows/`:

| Workflow | Runs on | Does |
| --- | --- | --- |
| `ci.yml` | every push to `main`, every pull request | the tests, the jar, and the image built from it, which draws a sample model's views with no network, as root and as the runner's user, and the repository's test model with the built-in renderer |
| `release.yml` | a tag `v<major>.<minor>.<patch>` | the jar at the tag's version and its checksum, attached to a GitHub release with the changelog's section as its text; the image pushed to GHCR; then the demo site |
| `demo.yml` | each release, and by hand | every sample model's documentation, one folder each, on GitHub Pages |
| `dependency-graph.yml` | a push to `main` that changes a build file, and by hand | the list of the Java libraries in the jar, sent to GitHub, so that its security alerts cover them. GitHub does not read Gradle builds by itself |
| `diagram-viewport.yml` | every push to `main`, every pull request, a tag `diagram-viewport-v<version>`, and by hand | the npm package of the pages' SVG viewport, packed and tried in an empty project; on the tag, staged on npm ([Releasing the viewport package](#releasing-the-viewport-package)) |

The workflows name each action by the commit of one of its releases, with the version in a comment beside it. A tag
such as `v7` can be moved to other code, but a commit always stands for the same code.

Once a week, Dependabot looks for newer versions of these actions and opens one pull request that changes the commits
and the comments (`.github/dependabot.yml`). Before you merge it, read what changed in each action, because an action
runs with the job's token. To take a newer version by hand, change the commit and the comment together. This command
prints the commit of a version:

```bash
gh api repos/actions/checkout/commits/v7.0.1 --jq .sha
```

The GitHub template in [`ci/`](../ci/README.md) names its actions by their major version instead, so that a repository
that copies the template gets their fixes without changing it.

### Making a release

`scripts/release.py` makes a release. It needs Python 3.9 or later, Git, and the GitHub CLI signed in to an account
that may push `main` and tags to `origin` on GitHub. Before the release:

- write the release notes under `## Unreleased` in `CHANGELOG.md`, which also become the text of the release on
  GitHub;
- say in [Current state](04-current-state.md) what the release brings: name its version under *Implementation status*,
  and in the Summary write a paragraph that begins with "The last release is `<version>`". The script stops when one
  of the two is missing;
- commit both, with everything else that goes into the release.

Then run it from a checkout of `main` without uncommitted changes:

```bash
scripts/release.py <version>             # shows what the release would change, and changes nothing
scripts/release.py <version> --publish   # makes the release
```

The version is `major.minor.patch`. It must be greater than the version in `gradle.properties`, and no tag of the
same or a later version may exist. With `--publish`, the script:

1. sets the version in `gradle.properties`, sets it with the release's date in the two lines of
   [Current state](04-current-state.md) that say them, and moves the release notes from `## Unreleased` to a new
   section `## <version> — <date>`;
2. puts the version in the examples in the README, `ci/`, `docs/00-cli.md` and this page: the jar's name and the
   image tag that pins one release. The image tag the CI templates run, `:<major>.<minor>`, changes only at a new
   minor or major version, because it stands for the latest patch release;
3. commits these files as `Release v<version>` and pushes `main`;
4. waits for CI to pass on that commit, then tags the commit `v<version>` and pushes the tag;
5. waits for the release workflow, which also publishes the demo site.

CI and the release workflow run the tests. The script runs none, so run `./gradlew test` first.

The text of the release on GitHub is the version's section of the changelog, followed by a link to all changes since
the release before it. The release workflow makes the text with this command, which works for every version that has a
section:

```bash
scripts/release.py <version> --notes
```

To change the text of a release that is already on GitHub, save the new text to a file and run
`gh release edit v<version> --notes-file <file>`.

If the script stops, it undoes nothing. Look at `git status` and at GitHub Actions, commit any files it prepared and
any fix, and run:

```bash
scripts/release.py <version> --publish --resume
```

Resuming needs the version and the dated changelog section committed on `main`. The script waits for CI again. If the
tag already exists, the script uses it only when it points to the current commit. If the release workflow failed after
the tag was pushed, rerun its failed jobs in GitHub Actions before resuming. If `main` takes changes through pull
requests only, merge the version changes that way, then run `--publish --resume` from a clean checkout of `main`.

### Checking a download

Each release from 0.4.2 on has a file `SHA256SUMS` with the SHA-256 checksum of its jar. To check a jar, download both
files to one folder and run there:

```bash
sha256sum --check SHA256SUMS         # Linux
shasum -a 256 --check SHA256SUMS     # macOS
```

The command prints the jar's name and `OK`. For an earlier release, compare the jar's checksum with the one that
GitHub shows beside the file on the release's page.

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
- *Dependency graph* and *Dependabot alerts* switched on in the repository's security settings. Without the first,
  GitHub refuses the list of `dependency-graph.yml`. Without the second, it reports nothing about the libraries.
- After the first release, the `rdf2docs` package's visibility set to *Public* under the organisation's
  *Packages*, so that anyone can pull the image.

### Releasing the viewport package

The pages' SVG viewport, in `packages/diagram-viewport/`, is also the npm package `@linked.archi/diagram-viewport`, for
other pages that show a diagram. The package has a version of its own, in `packages/diagram-viewport/package.json`,
and tags of its own, `diagram-viewport-v<version>`. A release of rdf2docs does not release the package, and a tag of
the package starts no other workflow than `diagram-viewport.yml`:

| Event | Jobs |
| --- | --- |
| a pull request, a push to `main`, *Run workflow* | `version` and `package`; nothing is published |
| a tag `diagram-viewport-v0.2.0` | the same, then `npm`: `@linked.archi/diagram-viewport@0.2.0` staged on npm under the dist-tag `latest` |
| a tag `diagram-viewport-v0.3.0-rc.1` | the same, under the dist-tag `next` |

- **`version`** fails a run whose tag is not `diagram-viewport-v<version>` with the version that `package.json` has.
- **`package`** stages the package with Gradle (`./gradlew stageDiagramViewport`: the folder's files and the
  repository's `LICENSE`), packs it with `npm pack`, and installs the packed file into an empty project. There the
  package must say the version, hold the folder's files and the licence unchanged and no other file, and load in Node.
  The file's SHA-256 and npm integrity go to the run's summary. On a tag, the file is the one that `npm` stages.
- **`npm`** runs on a tag only, in the environment `npm`: `npm stage publish <file> --access public --tag <dist-tag>
  --provenance`. npm takes the run's OIDC token for this repository, this workflow and this environment (trusted
  publishing), so the job has no secret. The trusted publisher may only stage a version. The version is public once a
  maintainer approves it on npm, with two-factor authentication, so neither a changed workflow nor a GitHub account
  alone can publish one.

Once per repository, before the first release through the workflow:

- On GitHub, *Settings → Environments*: an environment `npm`, with a required reviewer, and under *Deployment branches
  and tags* the tag rule `diagram-viewport-v*` and no other rule. With one maintainer, clear *Prevent self-review*.
  Do this before the first tag. If a job names an environment that the repository does not have, GitHub creates the
  environment without rules, and the job `npm` then stages the package without waiting for a review.
- On GitHub, *Settings → Rules → Rulesets*: a ruleset for the tags `diagram-viewport-v*`, so that only maintainers
  create, move or delete them.
- On npm, the package's *Settings → Trusted publishing*: GitHub Actions, the organization `linked-archi`, the
  repository `rdf2docs`, the workflow `diagram-viewport.yml` and the environment `npm`. Under *Allowed actions*, leave
  *Allow npm publish* and *Allow npm dist-tag* unchecked, because `npm stage publish`, which is always allowed, is all
  that the workflow runs. A configuration that no release has used expires 48 hours after it is made, so add it just
  before the release, or delete it and add it again ([trusted publishing](https://docs.npmjs.com/trusted-publishers/),
  [staged publishing](https://docs.npmjs.com/staged-publishing)).

`scripts/release_diagram_viewport.py` makes a release's tag. It needs what `scripts/release.py` needs. Before the
release, describe the version in `CHANGELOG.md`, in an entry that names the package and the version as the entry for
0.2.0 does (`` `@linked.archi/diagram-viewport` 0.2.0 ``), and commit the entry with everything else that goes into
the version. A pre-release needs the entry of its final version. Then run the script from a checkout of `main` without
uncommitted changes:

```bash
scripts/release_diagram_viewport.py <version>             # shows what the release would do, and changes nothing
scripts/release_diagram_viewport.py <version> --publish   # makes the tag
```

The version is `major.minor.patch`, or a pre-release such as `0.3.0-rc.1`. No tag of the same or a later version of
the package may exist. With `--publish`, the script:

1. checks that the environment `npm` exists and has a required reviewer, and stops without any change if it does
   not;
2. sets the version in `packages/diagram-viewport/package.json` and commits the file as `Release diagram-viewport
   <version>`, unless the file has the version already;
3. pushes `main`, and waits for `ci.yml` and `diagram-viewport.yml` to pass on that commit;
4. tags the commit `diagram-viewport-v<version>` and pushes the tag.

If the script stops, it undoes nothing. Correct the fault and run the same command again: it makes no second commit
and no second tag. If `main` takes changes through pull requests only, merge the new version that way, then run the
script from a clean checkout of `main`, where it only tags.

Two approvals then publish the version:

1. In *Actions*, the tag's run waits at the job `npm` for the environment's reviewer: *Review deployments*, then
   approve. The summary of the job `package` gives the file's SHA-256 and integrity.
2. On npm, with two-factor authentication: *Approve* on the package's *Staged Packages* tab, or
   `npm stage list @linked.archi/diagram-viewport` for the id, then `npm stage approve <stage-id>`. Until then,
   `npm install @linked.archi/diagram-viewport@<version>` finds nothing.

If the job `npm` fails, for example because npm has no trusted publisher for the workflow yet, correct the setup and
choose *Re-run failed jobs* in the run. The tag stays as it is, and the job stages the file that the run packed.

To check a release, compare npm's integrity with the one in the run's summary. The version's page on npmjs.com shows
its provenance.

```bash
npm view @linked.archi/diagram-viewport@<version> dist.integrity
```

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

- `renderer.js`, the page's script: `renderer.ts` and `layers.ts` of `scripts/la-gram-renderer/`, bundled with
  `@linked.archi/la-gram-canvas` and `@linked.archi/kernel`, and `index.html`;
- `web_bg.wasm`, Oxigraph's WebAssembly, which the kernel's store runs on;
- `assets/`, the kernel's own copy of the metamodels it bundles, laid out as meta.linked.archi publishes them;
- `VERSIONS`, every package bundled and its version, and `THIRD-PARTY.txt`, their licences.

It is kept in the repository, so that building the jar needs no Node. Build it again after a release of
la-gram-canvas or of the kernel, with Node 22 or later:

```bash
scripts/la-gram-renderer/build.sh                 # la-gram-canvas at the version versions.txt names
scripts/la-gram-renderer/build.sh 0.7.1           # another version, from npm
scripts/la-gram-renderer/build.sh linked.archi-la-gram-canvas-0.7.1.tgz   # a packed build of la-gram's
```

The kernel is the version `scripts/la-gram-renderer/package.json` pins, the one la-gram-canvas names as its peer;
change it there and in its lock (`npm install --package-lock-only`). A packed la-gram-canvas comes from la-gram's
repository: `npm run build:canvas`, then `npm pack ./dist/canvas`. Use one to try a la-gram that is not released yet.
A release of rdf2docs has a page built from published packages. Before a release, check that `VERSIONS` names no
pre-release, such as `0.8.0-alpha`.

`LaGramRendererTest`, `AnnotationLayersTest` and `CustomMetamodelTest` draw views in the Chrome or Chromium they find.
`LaGramRendererTest` also draws one as a container would, without Chrome's sandbox. `AnnotationLayersTest` opens the
view's page in it as well, ticks the layers, and compares the drawings it saves with la-gram's own. Where there is
neither Chrome nor Chromium, the tests that need it are skipped. Two tests of `LaGramRendererTest` need none, because a
shell script stands in for Chrome. One stops a run while it draws, and the other gives a run a Chrome that does not
start. Both check that the run leaves nothing of Chrome behind.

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
reads the decoration symbols there to draw the lines' ends. la-gram's renderer reads the symbols from the kernel's own
copy of the metamodels, which the jar carries.
Without a network, a run links the pictures unchecked, the built-in renderer draws the ends from their built-in
geometry, and the pages show the published pictures and glyphs only once they are online.

## The libraries the pages carry

`src/main/resources/site/vendor/` holds D3 7.9.0, Cytoscape.js 3.34.3 and Oxigraph 0.5.11, with their licences in
`LICENSES.md`. Oxigraph's web build is an ES module that fetches its `.wasm` file, neither of which loads in a page
opened from disk; it is kept as a classic script, its exports `window.oxigraph`, and its WebAssembly as base64 in
`oxigraph-0.5.11-wasm.js`. To update it, take `web.js` and `web_bg.wasm` from the `oxigraph` npm package, drop the
`export` keywords and the `import.meta.url` default (the page passes the bytes to `initSync`), and set
`window.oxigraph` to its exports, as `LICENSES.md` describes.
