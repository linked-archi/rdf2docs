# Trial: la-gram's renderer for published diagrams

2026-12-05, on ArchiSurance: sample-models `integrated/archisurance/archisurance.trig`, 75,189 quads, 11 models,
83 views. Drawn by rdf2docs 0.1.1 and by `@linked.archi/la-gram-canvas` on kernel `0.1.7`, in headless Chrome. The
canvas package was built from la-gram `0.6.0-alpha` (`a05be02` and the change that gives it la-gram's version).

## Method

- **rdf2docs**: the fat JAR on Java 25, as `playground/run-sample.sh archisurance` runs it: `generate --input … --base
  https://linked.archi/examples/archisurance/ --graph-config playground/config/graph-config.yml`.
- **la-gram-canvas**: a page bundled with esbuild from the kernel and the canvas package, as a publishing host would
  use them:
  1. `ModelIO.load` puts every quad into the default graph.
  2. The kernel's loader loads the declared metamodels, bundled first, then from meta.linked.archi.
  3. The palette is generated.
  4. `renderDiagramPreview` draws each view.
  5. Each drawing is serialized as XML, as la-gram's *Export view as SVG* does (`DiagramCanvas.toSvg`).

  playwright-core drove the system Chrome. The package draws with `toSvgElement`, the function la-gram's export
  uses, so its drawings are la-gram's own.
- **Compared** for each view:
  - size (`viewBox`), shapes and lines;
  - shapes painted over by a filled shape drawn after them that contains their box;
  - screenshots of six views.

## Results

| | rdf2docs 0.1.1 | la-gram-canvas |
| --- | --- | --- |
| Views drawn | 70 of 83; no drawing for the 13 without layout | 83 of 83; the 13 without layout stacked at one point |
| In the 70 both drew | 993 shapes, 408 lines | 770 shapes, 408 lines |
| Same size, shapes and lines as the other | 47 of the 70 | 47 of the 70 |
| Model elements hidden under a filled shape drawn after them | 345, in 29 views | 28, in 4 views |
| Time | the whole site, 1,961 pages: 8.1 s; 9 s with the JVM's start | load 1.0 s, 5 metamodels 2.6 s, palette 0.8 s, 83 drawings 1.4 s (median 14 ms, longest 62 ms); 6 s in the page, 11 s with Chrome's start |

1. **The lines and the element shapes agree.** Both drew all 408 lines and the same 770 element shapes, in the same
   places.
2. **223 shapes only rdf2docs draws** are the exchange file's `Label` nodes: notes and references to other views.
   The conversion kept each one's box and style, but not its text or the view it refers to. Each is a bare
   `core-vis#Node`, with no element and no kind of figure.
   - rdf2docs draws such a node as an unnamed group box; la-gram draws nothing for it.
   - 21 of the views are made only of such nodes: the TOGAF navigation views (*Preliminary Phase*, *Phase A* to
     *Phase F*, *Gap analysis …*, *Baseline …* and *Target … Architecture*). They are blank in la-gram and grey
     boxes in rdf2docs.
   - The 113 cells of *Application Landscape Map (Baseline)* are such nodes too.
   - Neither tool can draw what the RDF does not hold, so the fix is in the ArchiMate converter.
3. **rdf2docs paints nested shapes before their container.** The data holds no drawing order. la-gram draws a
   nested shape above its container; rdf2docs often paints the container after it, and the container's fill covers
   it.
   - In 25 ArchiMate views, 309 element shapes are hidden this way, la-gram's none.
   - Examples: every node inside the locations of the three *Environments and Locations* diagrams, and the actors
     inside *Front Office* and *Back Office* in *Capability Realization (alt.)*.
4. **The BPMN pools cover their tasks in both tools.** In all three processes, the pools are painted after most of
   the shapes inside them. la-gram hides 16 shapes this way and rdf2docs 24. *Handle Claim* shows two of its tasks
   in la-gram and none in rdf2docs. Neither tool nests a task in its pool.
5. **Views without layout:** the PlantUML and LeanIX views and two ArchiMate matrices. rdf2docs draws nothing and
   lists the shapes. la-gram-canvas draws every shape at one point. A publishing adapter skips these views, or
   la-gram lays them out.
6. **The sample uses core-vis's earlier terms:** `core-vis#Node`, `bounds-x`…, and styles as blank nodes. The kernel
   reads them.
7. **Adoption is not for publishing.** la-gram's opening step (`ModelSession.adopt`) changed no drawing, and it
   adopts one model of the 11. A publishing adapter loads and draws without it.
8. **Metamodels:** the kernel bundles ArchiMate 3.2 and 4 but not BPMN, UML, LeanIX or Backstage. Those four came
   from meta.linked.archi; rdf2docs bundles notation for all six. A build without a network needs them bundled or
   cached.

## What a publishing adapter needs from la-gram-canvas

- The drawing as an SVG document, as `DiagramCanvas.toSvg` gives it, with its pictures inlined (`inlineImages`).
  Today the package puts an SVG element into a shadow root, and its pictures point at the server that drew it.
- The presentation context for each drawing; today it comes only from the palette.
- Each shape's node IRI beside the `data-element-iri` it already has, for rdf2docs' shape anchors
  (`{view}#node-{id}`) and its links to concept pages.
- A view with no layout reported, not drawn.

## Cost

These timings are the trial's own: the model in a bare `OxigraphRdfStore`, one drawing a view. The renderer as built
holds the model in the kernel's observable store, as la-gram does, and draws each view for every context:
ArchiSurance's 70 views for 9 contexts took 9 s in the page on kernel `0.1.7`, 4.2 s of it the palettes, and 16 s for
the whole site; on kernel `0.1.8`, 5.3 s, 0.9 s of it the palettes, and 11.6 s (2026-12-05,
[current state](../../../docs/04-current-state.md#la-grams-renderer)).

- **Generation needs more tools:** Node, the kernel, la-gram-canvas and a headless Chrome. The trial's page is about
  100 lines and its driver 120.
- **About 6 s more for a site of ArchiSurance's size,** 11 s with Chrome's start, most of it loading. The drawings
  themselves take 1.4 s.

## Not covered

- Overlapping shapes with a saved drawing order: ArchiSurance saves none.
- A style authored in the Studio.
- More than one presentation context.
- Deep links from the site's pages into a drawing.
- VIO Group's C4 and Structurizr views.
