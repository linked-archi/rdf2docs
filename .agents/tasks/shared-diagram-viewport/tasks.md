# Tasks

- [x] Share the SVG controls from one source between the generated site and `@linked-archi/diagram-viewport@0.1.0`.
- [x] Gradle test, fat JAR and package staging passed on 2026-11-28. All 35 Kotlin tests passed. Chromium opened
  the generated ArchiMate site from disk with the same script bytes as the installed workspace package. Fit,
  zoom, keyboard pan, switching presentation context, shape anchors, SVG download and the concept link passed.
  The workspace's strict-CSP host test covers keyboard and pointer pan, zoom, Fit, 1:1 and independent instances.
- [ ] Option for later evaluation. Use la-gram's renderer during publishing and verify the static page contract.
