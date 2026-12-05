# Graph reuse with la-gram

Recorded 2026-11-30 for later pickup. The [la-gram task list](../../../../../modellers/la-gram/.agents/specs/la-gram/tasks.md)
tracks the matching editor work.

## rdf2docs features for la-gram

- [ ] Use the Graph page's controls as a reference for Static and Live Force, Pause / Resume,
  Reheat, and advanced forces in la-gram. Compare both on the same small graph and record where
  the display and limits differ.
- [ ] Supply examples for Whole graph, centring on a saved view, view membership, model filters,
  folder navigation and label toggles. Record which edges each scope displays so la-gram can make
  the equivalent choices over its live model.

## la-gram features for rdf2docs

- [ ] Pilot la-gram's force layout in the existing D3 view. Verify seeded positions, stable
  refreshes, live dragging and bounded scheduling. Cover playback, sliders, SVG export,
  notation, resource links and opening the published site from disk.
- [ ] After both hosts qualify the pilot, agree on a renderer-independent layout entry point
  with configurable node geometry and motion limits. Deliver its browser build as a local
  asset in the generated site.
- [ ] Add Open in SPARQL for a focused semantic neighbourhood using the existing query page.
  Verify that the selected named-graph scope and query return the displayed relationship IRIs.
  Cover an edge between two outermost neighbours and view membership. Use the kernel query
  builder where the displayed neighbourhood follows its traversal rules.
