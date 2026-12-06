# Tasks

- [x] Share the SVG controls from one source between the generated site and `@linked.archi/diagram-viewport@0.1.0`.
- [x] Gradle test, fat JAR and package staging passed on 2026-11-28. All 35 Kotlin tests passed. Chromium opened
  the generated ArchiMate site from disk with the same script bytes as the installed workspace package. Fit,
  zoom, keyboard pan, switching presentation context, shape anchors, SVG download and the concept link passed.
  The workspace's strict-CSP host test covers keyboard and pointer pan, zoom, Fit, 1:1 and independent instances.
- [x] 2026-12-01. Pack the renamed viewport, SHA-256
  `c4d9a6bc500433eba41b22d684de5a1652e87135aaea0cd9967d1da93dbbf04f`.
  The 35 Kotlin tests and fat JAR build pass. The JAR and npm archive carry identical viewport script bytes.
  The workspace installs this archive and passes the host and interoperability checks.
- [x] Option for later evaluation. Use la-gram's renderer during publishing and verify the static page contract.
  - 2026-12-05: tried on ArchiSurance. All 83 views drew in 1.4 s, with the same lines and element shapes as
    rdf2docs. rdf2docs hides 309 nested element shapes in 25 ArchiMate views, which la-gram draws. The exchange
    file's 223 `Label` nodes lost their text and target in conversion. The package needs an SVG string, a
    presentation context for each drawing and node IRIs. See the [trial](renderer-trial.md).
  - 2026-12-05: built. `--renderer la-gram` is the default, `--chrome` names the browser, and the built-in
    renderer draws where no Chrome or Chromium is found. `LaGramRenderer.kt` serves the page that
    `scripts/la-gram-renderer/build.sh` builds on 127.0.0.1 and runs it in headless Chrome. Each view with a layout
    is drawn for each presentation context, and its shapes and lines link to their pages. 41 Kotlin tests pass, two
    of them in Chrome.
  - 2026-12-05: drawn the same with a network and without one. The page asks meta.linked.archi only for a language
    that neither the kernel nor rdf2docs' notation pack has. ArchiSurance's drawings are byte-identical either way,
    with no warnings. Of its 70 views with a layout, 49 are drawn. The other 21 hold only bare nodes: the sample's
    ArchiMate conversion (converter 1.3.0-SNAPSHOT) wrote the exchange file's `Label` nodes so, without their text.
    la-gram draws no such node, and the built-in renderer drew empty boxes. The converter now writes a note
    (`LabelNode`) with its text, or a reference to the view it opens (`ViewReferenceNode`), which the kernel reads
    as figures: the sample converted again has them drawn.
  - 2026-12-05: the container image runs Chromium's headless shell (Debian trixie, amd64 and arm64), with fonts
    that have Arial's metrics. It draws as root, and as another user, for whom Chrome runs without its sandbox. CI
    draws a sample model in the image both ways, with no network.

## Release with la-gram 0.6.0

Decision confirmed on 2026-12-05: rdf2docs is released together with la-gram 0.6.0, once both are tested and
verified, as `0.2.0`: the views drawn by la-gram's renderer by default is a change of behaviour, and the CI templates
move to `:0.2`. Before it, the sample models are converted again with the current converters (decision confirmed
on 2026-12-05), so that the demo site draws ArchiSurance's notes and view references. Order: kernel `0.1.8`, la-gram
`0.6.0` with its packages, then this.

- [x] 2026-12-05: kernel `0.1.8` pinned in `scripts/la-gram-renderer/package.json` and its lock, the renderer built
  with it and la-gram's canvas, `0.6.0-alpha` packed with `0.1.8` as its peer; `renderer.ts` no longer registers the
  pack's files under the documents their names are in, which the kernel now finds (Backstage's presentation
  contexts load from the pack). On ArchiSurance: the same 70 drawings but for the order of crossing lines (32) and
  which placement of an element placed twice keeps its IRI (4), their fragments the same; palettes 4.2 s → 0.9 s,
  the site 15.4 s → 11.6 s. 41 tests pass.
- [x] 2026-12-06: the renderer built from npm (`scripts/la-gram-renderer/build.sh` with no argument):
  `src/main/resources/lagram/VERSIONS` names la-gram-canvas `0.6.0` and kernel `0.1.8`. ArchiSurance's 70 drawings
  are byte for byte those of the `0.6.0-alpha` build.
- [x] 2026-12-05: the notation pack re-synced from linked-archi-meta (`scripts/sync-notation.sh`, 11 files). Its core,
  ArchiMate and Basic files are now byte-identical to the kernel's. The six samples' sites are unchanged with either
  renderer, blank-node labels aside.
- [x] 2026-12-05: how it works, described: the README; `docs/00-cli.md` (`--renderer`, `--chrome`, `CHROME_PATH`);
  `docs/01-architecture.md`, *Drawing the views*; the diagram in `docs/02-output-format.md` and
  `docs/02-features.md`; `docs/03-devops.md`, the image and *la-gram's renderer*; `docs/04-current-state.md`, its
  gaps, costs and checks; `ci/README.md`; NOTICE, for the renderer the jar carries; the CHANGELOG. The
  [trial](renderer-trial.md)'s timings measured again with the observable store.
- [x] 2026-12-05: sample-models' ArchiSurance, its ArchiMate part converted again (decision confirmed on 2026-12-05:
  only that part; sample-models holds no input for the others). The converters at `eeeed25` convert
  `archisurance.xml` with `type-mapping-archimate.yml`, now beside it, its 223 bare nodes as 131 notes and 92 view
  references, and the ten associations whose source is a relationship. Its four graphs and its ArchiMate 3.2
  report (12 violations, 63 warnings) replace the old ones in `archisurance.trig`; the BPMN, PlantUML, LeanIX and
  Backstage parts, the enrichment and the cross-model report are as they were. rdf2docs draws its 70 views with a
  layout, with either renderer, no warning. sample-models' READMEs, NOTICE and the change list (`CHANGES.md`, now
  in sample-models) no longer point to GitLab. Git provenance off: it would put the source commit's author and
  address in the public file.
- [x] 2026-12-06, with the renderer rebuilt: 41 tests; the container image, built from a clean context, passes CI's
  image step (acme-shop with no network, as root and as another user) and draws ArchiSurance's 70 views with no
  network and no warning; `docs/04-current-state.md` names canvas `0.6.0`.
- [x] 2026-12-06: CI and the demo site on GitHub with the change. CI on the push: the tests, the jar, and the image,
  which drew acme-shop with no network as root and as the runner's user (Chrome without a sandbox, the fallback).
  The demo site, run by hand from `main`, drew in the runner's Google Chrome (`/usr/bin/google-chrome`): 79 drawings,
  every one la-gram's — ArchiSurance 70 of its 83 views, VIO 6 of 11, the order domain 2, acme-shop 1 of 2; the UML
  shop's 3 PlantUML views have no layout to draw, and the payment platform has no views. VIO's one page skipped (an
  IRI with a fragment) was skipped on 2026-12-02 too.
- [x] 2026-12-06: released by `scripts/release.py 0.2.0 --publish`, after its dry run: CI on `Release v0.2.0`, the
  tag `v0.2.0` (`54059e8`), then the release workflow (7 min): the GitHub release *rdf2docs 0.2.0* with
  `rdf2docs-0.2.0-all.jar`; the image `0.2.0`, `0.2` and `latest`, each for `linux/amd64` and `linux/arm64`; the
  demo site deployed from the tag. Checked after: the arm64 image, pulled anonymously, says `rdf2docs 0.2.0`, and
  with no network draws acme-shop as root and as another user, and ArchiSurance's 70 views as another user, with no
  warning; the live demo links its six samples, its drawings la-gram's and the same as the demo from `main`'s.

## On npm

Decision confirmed on 2026-12-06: the viewport goes to npm with the platform's view packages, on a version line of
its own, published by hand from the archive Gradle stages.

- [x] 2026-12-06: the manifest names the repository and public npm, and the package has a NOTICE of its own: the
  repository's describes the jar, whose third-party code the package does not carry. Its script and types are byte
  for byte those of the `0.1.0` archive the workspace installs (`c4d9a6bc…`).
- [x] 2026-12-06: `0.1.0` published (`sha512-zbmhuc7v…`), the registry's copy byte for byte the archive packed
  from `5950da3` (`b0b462b5…`); installed by name in a clean project, it exports `mountDiagramViewport`.
- [x] 2026-12-06: the workspace installs it from npm; the README says how a version is released.
