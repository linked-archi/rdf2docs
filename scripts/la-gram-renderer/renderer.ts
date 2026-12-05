/**
 * The site's drawings by la-gram's renderer (`@linked.archi/la-gram-canvas`), made while the site is generated:
 * rdf2docs serves this page, the model and the assets on 127.0.0.1, opens it in headless Chrome, and takes back each
 * view's drawing for each presentation context, ready for its page (LaGramRenderer.kt). Built into
 * `src/main/resources/lagram/` by `build.sh`.
 *
 * The model is held as la-gram holds it: in the observable store, whose copy of the model graph answers the drawing's
 * reads without a crossing into Oxigraph. The metamodels come from the kernel's own assets first, then from the
 * notation rdf2docs keeps for the languages the kernel does not bundle, and from meta.linked.archi only for a language
 * in neither: a site is drawn offline, and alike with a network and without one, unless its model's language is in
 * neither.
 */
import { OxigraphRdfStore } from '@linked.archi/kernel/rdf-engine/rdf-store.js';
import { ObservableRdfStore } from '@linked.archi/kernel/rdf-engine/observable-store.js';
import { N3TtlParser } from '@linked.archi/kernel/rdf-engine/ttl-parser.js';
import { ModelIO } from '@linked.archi/kernel/import-export/model-io.js';
import { N3MetamodelLoader } from '@linked.archi/kernel/metamodel-manager/metamodel-loader.js';
import {
  BundledAssetSource,
  ChainedAssetSource,
  RemoteAssetSource,
  UploadedAssetSource,
  type AssetSource,
} from '@linked.archi/kernel/metamodel-manager/asset-sources.js';
import { getBundledMetamodel } from '@linked.archi/kernel/metamodel-manager/bundled-assets.js';
import { SparqlPaletteGenerator } from '@linked.archi/kernel/metamodel-manager/palette-generator.js';
import type { MetamodelAssetStatus, PaletteDefinition } from '@linked.archi/kernel/metamodel-manager/interfaces.js';
import { OxigraphViewManager } from '@linked.archi/kernel/model-manager/view-manager.js';
import type { LinkInfo, NodeInfo } from '@linked.archi/kernel/model-manager/interfaces.js';
import { labelOf } from '@linked.archi/kernel/model-manager/model-queries.js';
import { nn } from '@linked.archi/kernel/model-manager/vocabulary.js';
import { renderDiagramPreview } from '@linked.archi/la-gram-canvas';

/** What to draw (`/job.json`). */
interface Job {
  /** The model file, and its name, by which its format is told. */
  model: string;
  name: string;
  language: string;
  /** The views to draw: those with a layout. */
  views: string[];
  /** The presentation contexts to draw each for; `null` is each language's default notation. */
  contexts: (string | null)[];
  /** rdf2docs' notation files for the languages the kernel does not bundle, under `/pack/`. */
  pack: string[];
}

const CORE = 'https://meta.linked.archi/core#';
const META = 'https://meta.linked.archi/';
const XLINK = 'http://www.w3.org/1999/xlink';
/** What a shape's or a line's link to its concept's page names until rdf2docs, which knows the pages, puts the page in. */
const PAGE = 'la-gram-page:';
/**
 * The parts of a metamodel no drawing reads: one that cannot be had (offline, say, for a language rdf2docs keeps only
 * the notation of) is said in the log, not warned of.
 */
const NOT_DRAWN_FROM = new Set(['shapes', 'coreShapes', 'viewpoints', 'derivationRules', 'relationshipTables', 'referenceData', 'questions']);

const errors: string[] = [];

async function text(path: string): Promise<string> {
  const response = await fetch(path);
  if (!response.ok) throw new Error(`${path}: ${response.status}`);
  return response.text();
}

/** How far it has got, for rdf2docs' log: rdf2docs also takes a page silent for long as stopped. */
async function progress(message: string): Promise<void> {
  await fetch('progress', { method: 'POST', body: message });
}

/** Each drawing as soon as it is made: the shapes and lines drawn, one IRI a line, a blank line, the SVG. */
async function send(view: string, context: string | null, drawn: string[], svg: string): Promise<void> {
  const query = new URLSearchParams({ view, context: context ?? '' });
  await fetch(`drawing?${query}`, { method: 'POST', body: `${drawn.join('\n')}\n\n${svg}` });
}

async function main(): Promise<void> {
  const job = (await (await fetch('job.json')).json()) as Job;
  const started = performance.now();
  const since = () => `${Math.round(performance.now() - started)} ms`;
  const store = new ObservableRdfStore(await OxigraphRdfStore.create());
  const { quadCount } = new ModelIO(store).load(await text(job.model), job.name);
  await progress(`model read: ${quadCount} statements, ${since()}`);

  // Each file of the pack is found by what it says it is, and by the document that name is in, which is what the
  // loader asks for: `…/presentation-contexts#` for a manifest's `…/presentation-contexts#BackstagePresentationContexts`.
  const pack = new UploadedAssetSource();
  const files = await Promise.all(job.pack.map(async (path) => ({ path, text: await text(`pack/${path}`) })));
  for (const { path, documentIri, format } of pack.addFiles(files).documents) {
    const hash = documentIri?.indexOf('#') ?? -1;
    if (!documentIri || hash < 0 || hash === documentIri.length - 1) continue;
    const document = documentIri.slice(0, hash + 1);
    if (!(await pack.fetch(document))) pack.add(document, files.find((f) => f.path === path)!.text, format, path);
  }
  // The pack has what drawing needs of each language it keeps: the rest of such a language is not asked of the network.
  const packed = [...new Set(job.pack.map((path) => `${META}${path.split('/')[0]}/`))];
  const kept: AssetSource = { kind: 'uploaded', fetch: async () => null, claims: (iri) => packed.some((base) => iri.startsWith(base)) };
  const source = new ChainedAssetSource([
    new BundledAssetSource({ baseUrl: new URL('./', location.href).href }),
    pack,
    kept,
    new RemoteAssetSource({ timeoutMs: 10_000 }),
  ]);
  const loader = new N3MetamodelLoader(new N3TtlParser(), store, { kind: 'chain', fetch: (iri: string) => source.fetch(iri) });
  await loader.loadCoreAssets();
  const declared = new Set<string>();
  for (const predicate of ['modelConformsToMetamodel', 'conformsToMetamodel']) {
    for (const q of store.getQuads(null, nn(CORE + predicate), null, null)) if (q.object.termType === 'NamedNode') declared.add(q.object.value);
  }
  const metamodels = [];
  const unread = new Set<string>();
  for (const iri of declared) {
    try {
      const loaded = await loader.loadMetamodelByIri(getBundledMetamodel(iri)?.metamodelIri ?? iri);
      metamodels.push(loaded);
      for (const asset of loaded.assets) {
        if (asset.outcome !== 'error' && asset.outcome !== 'unavailable') continue;
        if (notDrawnFrom(asset, packed)) unread.add(asset.documentIri);
        else errors.push(`${iri}: ${asset.documentIri} ${asset.outcome}${asset.message ? `: ${asset.message}` : ''}`);
      }
    } catch (error) {
      errors.push(`${iri}: ${String(error)}`);
    }
  }
  await progress(`metamodels loaded: ${metamodels.length} of ${declared.size}, ${since()}`);
  if (unread.size) await progress(`not loaded, and not drawn from: ${[...unread].sort().join(', ')}`);
  const palettes = new Map<string | null, PaletteDefinition>();
  for (const context of job.contexts) {
    palettes.set(context, new SparqlPaletteGenerator(store).generatePalette(undefined, {
      metamodelIris: metamodels.map((m) => m.metamodelIri),
      defaultNotationSetIris: metamodels.flatMap((m) => (m.notationSetIri ? [m.notationSetIri] : [])),
      preferredLanguage: job.language,
      ...(context ? { presentationContextIri: context } : {}),
    }));
  }

  await progress(`palettes for ${job.contexts.length} presentation contexts, ${since()}`);

  // la-gram reads the notation's pictures and line ends from the kernel's copy, served here, laid out as
  // meta.linked.archi publishes them: the page drawn makes no request elsewhere. The drawing published names each at its
  // published IRI, as the site's pages name the notation's pictures.
  const local = new URL('assets/', location.href).href;
  const views = new OxigraphViewManager(store);
  const host = document.getElementById('host')!;
  for (const [n, viewIri] of job.views.entries()) {
    if (n > 0 && n % 100 === 0) await progress(`${n} of ${job.views.length} views drawn, ${since()}`);
    const view = views.getView(viewIri);
    if (view?.type !== 'Diagram') continue;
    // Each shape by the IRI the canvas keys it with: a figure by its node's, a placement by its element's — but an
    // element placed twice, the placement the canvas draws first (containers first, then as the view gives them) by
    // its element's, the others by their nodes'.
    const nodes = new Map<string, NodeInfo>();
    for (const node of containersFirst(views.getNodes(viewIri))) {
      nodes.set(node.nodeIri, node);
      if (node.elementIri && !nodes.has(node.elementIri)) nodes.set(node.elementIri, node);
    }
    // A line by its relationship's IRI, the first of a relationship drawn more than once; the others by their links'.
    const links = new Map<string, LinkInfo>();
    for (const link of views.getLinks(viewIri)) {
      links.set(link.linkIri, link);
      if (!links.has(link.relationshipIri)) links.set(link.relationshipIri, link);
    }
    for (const [index, context] of job.contexts.entries()) {
      try {
        const svg = renderDiagramPreview(host, {
          store, modelIri: view.modelIri ?? '', viewIri, palette: palettes.get(context)!, label: view.label,
          language: job.language, resolveAsset: (path) => local + path,
        });
        const drawn = publishable(svg, viewIri, context, `d${index}-`, nodes, links, palettes.get(context)!, store, job.language);
        await send(viewIri, context, drawn, new XMLSerializer().serializeToString(svg).split(local).join(META));
      } catch (error) {
        errors.push(`${viewIri}${context ? ` (${context})` : ''}: ${String(error)}`);
      }
    }
  }
  host.replaceChildren();
  await progress(`${job.views.length} views drawn, ${since()}`);
}

/**
 * Whether a metamodel's document that was not loaded changes no drawing: a part no drawing reads, or a part of a language
 * rdf2docs keeps the notation of, whose pack has what drawing needs of it, other than its notation and its contexts.
 */
function notDrawnFrom(asset: MetamodelAssetStatus, packed: readonly string[]): boolean {
  if (asset.role && NOT_DRAWN_FROM.has(asset.role)) return true;
  const kept = packed.some((base) => asset.documentIri.startsWith(base));
  return kept && asset.role !== 'notation' && asset.role !== 'presentationContexts';
}

/**
 * The drawing as rdf2docs' page has its drawings: `svg.la-diagram`, its context said; its definitions' ids its own
 * among the page's drawings; each shape and line with its fragment (`{view}#node-…`) as `data-frag`, and a link to its
 * concept's page with the concept's name. Returns the shapes and lines drawn, by IRI.
 */
function publishable(svg: SVGSVGElement, viewIri: string, context: string | null, prefix: string,
  nodes: Map<string, NodeInfo>, links: Map<string, LinkInfo>, palette: PaletteDefinition,
  store: Parameters<typeof labelOf>[0], language: string): string[] {
  for (const name of ['part', 'role', 'aria-label']) svg.removeAttribute(name);
  svg.setAttribute('class', 'la-diagram');
  if (context) svg.setAttribute('data-context', context);
  ownIds(svg, prefix);

  const typeLabels = new Map<string, string>();
  for (const group of palette.elementGroups) for (const type of group.elements) typeLabels.set(type.iri, type.label);
  for (const type of palette.relationshipTypes) typeLabels.set(type.iri, type.label);

  const drawn: string[] = [];
  for (const element of svg.querySelectorAll('g.djs-element')) {
    const id = element.getAttribute('data-element-id');
    if (!id) continue;
    const line = element.classList.contains('djs-connection');
    const node = line ? undefined : nodes.get(id);
    const link = line ? links.get(id) : undefined;
    const shape = node?.nodeIri ?? link?.linkIri;
    if (!shape) continue;
    drawn.push(shape);
    // A node or a link, as the page's styles name them: the one a fragment opens the page at is marked.
    element.classList.add(line ? 'link' : 'node');
    if (shape.startsWith(`${viewIri}#`)) element.setAttribute('data-frag', shape.slice(viewIri.length + 1));
    // A shape opens its element's page, a reference the view it stands for, a line its relationship's.
    const concept = node ? (node.figure ? (node.figure.kind === 'reference' ? node.figure.view : undefined) : node.elementIri) : link?.relationshipIri;
    const visual = element.querySelector(':scope > .djs-visual');
    if (!concept || !visual) continue;
    const typeIri = visual.querySelector('[data-type-iri]')?.getAttribute('data-type-iri') ?? undefined;
    const name = labelOf(store as never, concept, language);
    const type = typeIri ? typeLabels.get(typeIri) : undefined;
    const anchor = svg.ownerDocument.createElementNS(svg.namespaceURI, 'a');
    anchor.setAttribute('href', PAGE + concept);
    anchor.setAttributeNS(XLINK, 'xlink:href', PAGE + concept);
    const title = svg.ownerDocument.createElementNS(svg.namespaceURI, 'title');
    title.textContent = type && name ? `${name} — ${type}` : name || type || '';
    anchor.append(title, ...visual.childNodes);
    visual.append(anchor);
  }
  return drawn;
}

/** The nodes as la-gram's canvas adds them: each container before what is drawn inside it, otherwise in the view's order. */
function containersFirst(nodes: readonly NodeInfo[]): NodeInfo[] {
  const byElement = new Map(nodes.map((n) => [n.elementIri, n]));
  const depth = (node: NodeInfo): number => {
    let d = 0;
    const seen = new Set<string>();
    for (let p = node.parentElementIri; p && byElement.has(p) && !seen.has(p); p = byElement.get(p)!.parentElementIri) {
      seen.add(p);
      d++;
    }
    return d;
  };
  return nodes.map((node) => [depth(node), node] as const).sort((a, b) => a[0] - b[0]).map(([, node]) => node);
}

/** The drawing's definitions under ids of its own, and what refers to them: another drawing on the page may share them. */
function ownIds(svg: SVGSVGElement, prefix: string): void {
  const renamed = new Map<string, string>();
  for (const element of svg.querySelectorAll('[id]')) {
    renamed.set(element.id, prefix + element.id);
    element.id = prefix + element.id;
  }
  if (!renamed.size) return;
  for (const element of svg.querySelectorAll('*')) {
    for (const attribute of [...element.attributes]) {
      let value = attribute.value.replace(/url\(#([^)]+)\)/g, (whole, id: string) => (renamed.has(id) ? `url(#${renamed.get(id)})` : whole));
      if ((attribute.localName === 'href') && value.startsWith('#') && renamed.has(value.slice(1))) value = `#${renamed.get(value.slice(1))}`;
      if (value !== attribute.value) element.setAttributeNS(attribute.namespaceURI, attribute.name, value);
    }
  }
}

main()
  .catch((error) => errors.push(String((error as Error)?.stack ?? error)))
  .finally(() => fetch('done', { method: 'POST', body: errors.join('\n') }));
