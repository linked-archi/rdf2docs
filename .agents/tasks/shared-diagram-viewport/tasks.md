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
    with no warnings. Of its 70 views with a layout, 49 are drawn. The other 21 hold only nodes the ArchiMate
    conversion left without their text (the exchange file's `Label` nodes), which la-gram does not draw either. The
    built-in renderer drew them as empty boxes.
  - 2026-12-05: the container image runs Chromium's headless shell (Debian trixie, amd64 and arm64), with fonts
    that have Arial's metrics. It draws as root, and as another user, for whom Chrome runs without its sandbox. CI
    draws a sample model in the image both ways, with no network.

## Release with la-gram 0.6.0

Decision confirmed on 2026-12-05: rdf2docs is released together with la-gram 0.6.0, once both are tested and
verified.

- [ ] Rebuild the renderer once `@linked.archi/la-gram-canvas@0.6.0` is on npm: run
  `scripts/la-gram-renderer/build.sh` with no argument. `src/main/resources/lagram/VERSIONS` then names `0.6.0`, not
  `0.6.0-alpha`. If kernel `0.1.8` comes out first, which reads a view in IRI order, pin it in
  `scripts/la-gram-renderer/package.json` and its lock. The canvas names the kernel as its peer.
- [ ] Decide whether the release takes the notation pack as linked-archi-meta has it now:
  `scripts/sync-notation.sh` would change 12 of its files.
- [ ] Describe how it works: the README, `docs/00-cli.md` (`--renderer`, `--chrome`, `CHROME_PATH`),
  `docs/03-devops.md` (the image's Chromium) and the CHANGELOG. The [trial](renderer-trial.md)'s timings were
  taken with the model in a bare Oxigraph store, not the observable store the renderer uses. Measure them again.
- [ ] CI and the demo site on GitHub with the change. ubuntu-latest has Google Chrome, so the demo site is drawn
  by la-gram's renderer.
