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
- [ ] Option for later evaluation. Use la-gram's renderer during publishing and verify the static page contract.
  - 2026-12-05: tried on ArchiSurance. All 83 views drew in 1.4 s, with the same lines and element shapes as
    rdf2docs. rdf2docs hides 309 nested element shapes in 25 ArchiMate views, which la-gram draws. The exchange
    file's 223 `Label` nodes lost their text and target in conversion. The package needs an SVG string, a
    presentation context for each drawing and node IRIs. See the [trial](renderer-trial.md).
