/**
 * The site's drawings by la-gram's renderer (`@linked.archi/la-gram-canvas`), made while the site is generated:
 * rdf2docs serves this page, the model and the assets on 127.0.0.1, opens it in headless Chrome, and takes back each
 * view's drawing for each presentation context, ready for its page (LaGramRenderer.kt). Built into
 * `src/main/resources/lagram/` by `build.sh`.
 *
 * The model is held as la-gram holds it: in the observable store, whose copy of the model graph answers the drawing's
 * reads without a crossing into Oxigraph. The metamodels come from the folders given with `--metamodels` first, read as
 * la-gram reads a folder uploaded to it, then from the kernel's own assets, then from the notation rdf2docs keeps for
 * the languages the kernel does not bundle, and from the network, at the metamodel's IRI, only for a language in none of
 * them: a site is drawn offline, and alike with a network and without one, unless its model's language is in none of
 * them. Nothing under a folder's metamodel is asked of the network: the metamodel may not be published.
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
import { renderCompleteDiagramPreview } from '@linked.archi/la-gram-canvas';
import { ViewLayers, isEmpty, keyOf, type LayerSet } from './layers.js';

/** What to draw (`/job.json`). */
interface Job {
  /** The model file, and its name, by which its format is told. */
  model: string;
  name: string;
  language: string;
  /** The views to draw: those with a layout. */
  views: ViewToDraw[];
  /**
   * The presentation contexts to draw each view for; `null` is each language's default notation. A view's page opens
   * with the first.
   */
  contexts: (string | null)[];
  /** rdf2docs' notation files for the languages the kernel does not bundle, under `/pack/`. */
  pack: string[];
  /**
   * The folders given with `--metamodels`, numbered from 1 in the order given: the paths of their RDF documents and
   * images, each served at `/metamodels/{folder}/{path}`, and the bases of their manifests. Nothing under such a base
   * is asked of the network. la-gram claims a manifest's base only when another document of the upload is under it
   * (the kernel's KD-27); rdf2docs claims it for a metamodel kept in one file too.
   */
  metamodels?: { folder: number; documents: string[]; images: string[]; claimed?: string[] }[];
}

interface ViewToDraw {
  iri: string;
  /** The view's annotation layers (`arch-vis:Overlay`), by IRI, the one drawn on top first. */
  layers: string[];
  /**
   * The layers that are shown when the view's page opens, by their numbers in `layers`. A view that holds nothing but
   * annotations opens with all of them.
   */
  shown: number[];
}

const CORE = 'https://meta.linked.archi/core#';
const META = 'https://meta.linked.archi/';
const XLINK = 'http://www.w3.org/1999/xlink';
/** What a shape's or a line's link to its concept's page names until rdf2docs, which knows the pages, puts the page in. */
const PAGE = 'la-gram-page:';
/**
 * What a drawing names an image of a `--metamodels` folder by, `la-gram-asset:{folder}/{path}`, until rdf2docs puts
 * in the address of the site's copy.
 */
const ASSET = 'la-gram-asset:';
/** Where this page serves the folders' files. */
const SERVED = new URL('metamodels/', location.href).href;
/** The extensions of the images a folder may hold, as la-gram's upload keeps them. */
const IMAGE = /\.(svg|png|jpe?g|gif|webp)$/i;
/**
 * The parts of a metamodel no drawing reads: one that cannot be had (offline, say, for a language rdf2docs keeps only
 * the notation of) is said in the log, not warned of.
 */
const NOT_DRAWN_FROM = new Set(['shapes', 'coreShapes', 'viewpoints', 'derivationRules', 'relationshipTables', 'referenceData', 'questions']);

const errors: string[] = [];

/** The folders given with `--metamodels`, once read; their paths start with the folder's number. */
let given: UploadedAssetSource | undefined;
/**
 * The bases of the folders' manifests, as rdf2docs claims them (the job's `claimed`), and as this page reads them, so
 * that an address is compared with a base read the same way.
 */
let claimedBases: string[] = [];
/** The addresses under a folder's metamodel that were asked for and are in no folder: not asked of the network. */
const refused = new Set<string>();

/** The address this page serves a folder's file at, from its path in `given`: `{folder}/{path}`. */
function served(path: string): string {
  return SERVED + path.split('/').map(encodeURIComponent).join('/');
}

/** A percent-encoded letter, digit, `-`, `.`, `_` or `~`, which a server reads as the character itself. */
const UNRESERVED_ESCAPE = /%(?:3[0-9]|4[1-9A-F]|5[0-9AF]|6[1-9A-F]|7[0-9AE]|2[DE])/gi;

/**
 * The address as written, the address a browser asks for when it is given it (asBrowserReads), and that address with
 * each run of slashes in its path written as one (withSlashesFolded), so that an address under a folder's metamodel is
 * matched however it is spelled. An address that starts with `//` is read with `http:` and with `https:`, since it
 * takes the scheme of the page it is on.
 */
function spellings(address: string): string[] {
  const found = new Set([address]);
  const cleaned = address.replace(/[\t\n\r]/g, '').trim();
  for (const scheme of /^[\\/]{2}/.test(cleaned) ? ['http:', 'https:'] : ['']) {
    const read = asBrowserReads(scheme + cleaned);
    if (read) {
      found.add(read);
      found.add(withSlashesFolded(read));
    }
  }
  return [...found];
}

/**
 * The address, as asBrowserReads returns it, with each run of slashes in its path written as one slash. nginx and
 * Apache read `/a//b` as `/a/b` by default, so both ask a server for the same file.
 */
function withSlashesFolded(address: string): string {
  const pathAt = address.indexOf('/', address.indexOf('://') + 3);
  if (pathAt === -1) return address;
  const queryAt = address.slice(pathAt).search(/[?#]/);
  const end = queryAt === -1 ? address.length : pathAt + queryAt;
  return address.slice(0, pathAt) + address.slice(pathAt, end).replace(/\/{2,}/g, '/') + address.slice(end);
}

/**
 * The address a browser asks for when it is given the http(s) [address], in the form a server reads alike however it
 * was written; null when it is not an http(s) address. That is the address as `URL` reads it (the scheme and the host
 * in lower case, backslashes as slashes, `.` and `..` segments resolved, the default port left out, an IPv4 address in
 * its dotted form), without a user name, a password or a trailing dot of the host, and with the percent-encoded
 * letters, digits and `-._~` of its path decoded and its other percent-encodings in upper case.
 */
function asBrowserReads(address: string): string | null {
  let url: URL;
  try {
    url = new URL(address);
  } catch {
    return null;
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
  const path = url.pathname
    .replace(UNRESERVED_ESCAPE, (escape) => String.fromCharCode(parseInt(escape.slice(1), 16)))
    .replace(/%[0-9a-f]{2}/gi, (escape) => escape.toUpperCase());
  return `${url.protocol}//${url.hostname.replace(/\.$/, '')}${url.port ? `:${url.port}` : ''}${path}${url.search}${url.hash}`;
}

/**
 * Where an image address is read from instead of where it points: this page's copy when a folder has the image, as
 * la-gram finds an uploaded image (the kernel's KReq 3.8); `null` when the address is under a folder's metamodel and no
 * folder has the image (KReq 3.7); `undefined` for any other address. The address is matched in each of its
 * spellings, so that `HTTP://`, `//` or a `..` segment does not lead around the folders.
 */
function folderImage(address: string): string | null | undefined {
  if (!given) return undefined;
  const forms = spellings(address).filter((form) => /^https?:\/\//.test(form) && !form.startsWith(SERVED));
  if (!forms.length) return undefined;
  for (const form of forms) {
    const clean = form.replace(/[?#].*$/, '');
    if (!IMAGE.test(clean)) continue;
    const path = given.resourcePathFor(clean);
    if (path) return served(path);
  }
  const folders = given;
  return forms.some((form) => folders.claims(form) || claimedBases.some((base) => form.startsWith(base))) ? null : undefined;
}

// What the canvas fetches itself, such as a line end's symbol, is read the same way.
const nativeFetch = window.fetch.bind(window);
window.fetch = (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
  const address = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
  const instead = folderImage(address);
  if (instead === undefined) return nativeFetch(input, init);
  if (instead === null) {
    refused.add(address);
    return Promise.resolve(new Response(null, { status: 404, statusText: 'Not in the --metamodels folders' }));
  }
  return nativeFetch(instead, init);
};

/**
 * The address an image is loaded from in place of [address]: this page's copy of a folder's image; '' for an address
 * under a folder's metamodel that no folder has, which is then not asked of the network; otherwise the address itself.
 */
function imageAddress(address: string): string {
  const instead = folderImage(address.trim());
  if (instead === undefined) return address;
  if (instead === null) {
    refused.add(address.trim());
    return '';
  }
  return instead;
}

// What the canvas loads as an image is read the same way, wherever its address comes from: the palette, a node's own
// icon or an element's own picture. A badge, an icon or a picture is an SVG <image>, whose href the canvas sets, and a
// picture is measured with an Image; neither load goes through fetch(), and both start as soon as the address is set.
const setAttribute = Element.prototype.setAttribute;
const setAttributeNS = Element.prototype.setAttributeNS;
const isHref = (name: string) => name === 'href' || name.endsWith(':href');
SVGImageElement.prototype.setAttribute = function setImageAttribute(this: SVGImageElement, name: string, value: string): void {
  setAttribute.call(this, name, isHref(name) ? imageAddress(String(value)) : value);
};
SVGImageElement.prototype.setAttributeNS = function setImageAttributeNS(
  this: SVGImageElement, namespace: string | null, name: string, value: string,
): void {
  setAttributeNS.call(this, namespace, name, isHref(name) ? imageAddress(String(value)) : value);
};
const imageSource = Object.getOwnPropertyDescriptor(HTMLImageElement.prototype, 'src')!;
Object.defineProperty(HTMLImageElement.prototype, 'src', {
  ...imageSource,
  set(this: HTMLImageElement, value: string) {
    imageSource.set!.call(this, imageAddress(String(value)));
  },
});

// A colour that is a url() of another document, or that has a backslash, with which CSS writes url( in other ways
// (`\75 rl(…)`), would be asked of that document's address wherever the drawing is shown. core-vis allows neither as a
// colour. Such a value is drawn as none, as Chrome draws a paint it cannot load. A url(#…) of the drawing's own
// definitions is kept, quoted or not, with CSS's whitespace (space, tab, line feed, carriage return, form feed) around
// the quote; JavaScript's \s also matches other spaces, which CSS reads as part of the address. The spaces and the
// quote are matched inside the lookahead, so that backtracking cannot skip the `#`, and each run of spaces by one `*`
// only, so that a long colour is checked in time linear in its length.
const PAINTS = new Set(['fill', 'stroke', 'mask', 'clip-path', 'filter', 'marker-start', 'marker-mid', 'marker-end']);
const OUTSIDE_URL = /\\|url\((?![ \t\n\r\f]*(?:['"][ \t\n\r\f]*)?#)/i;
const paint = (name: string, value: string) => (PAINTS.has(name.toLowerCase()) && OUTSIDE_URL.test(String(value)) ? 'none' : value);
SVGElement.prototype.setAttribute = function setSvgAttribute(this: SVGElement, name: string, value: string): void {
  setAttribute.call(this, name, paint(name, value));
};
SVGElement.prototype.setAttributeNS = function setSvgAttributeNS(
  this: SVGElement, namespace: string | null, name: string, value: string,
): void {
  setAttributeNS.call(this, namespace, name, paint(name, value));
};

/**
 * Puts this page's copy in place of every address of a folder's image in a palette: the canvas draws a glyph or a
 * picture from the address the palette gives, and offers no other way to point it at an uploaded image.
 */
function withFolderImages<T>(value: T, seen = new WeakSet<object>()): T {
  if (typeof value === 'string') {
    const instead = folderImage(value);
    return (typeof instead === 'string' ? instead : value) as T;
  }
  if (!value || typeof value !== 'object' || seen.has(value)) return value;
  seen.add(value);
  if (value instanceof Map) {
    for (const [key, item] of value) value.set(key, withFolderImages(item, seen));
  } else if (Array.isArray(value)) {
    value.forEach((item, index) => { value[index] = withFolderImages(item, seen); });
  } else {
    const record = value as Record<string, unknown>;
    for (const key of Object.keys(record)) record[key] = withFolderImages(record[key], seen);
  }
  return value;
}

async function text(path: string): Promise<string> {
  const response = await fetch(path);
  if (!response.ok) throw new Error(`${path}: ${response.status}`);
  return response.text();
}

/**
 * Time, in milliseconds, after which the page reports how far it has got with the drawings of one view. rdf2docs takes a
 * page that is silent for 120 s as stopped.
 */
const REPORT_AFTER = 30_000;

/** How far it has got, for rdf2docs' log: rdf2docs also takes a page silent for long as stopped. */
async function progress(message: string): Promise<void> {
  await fetch('progress', { method: 'POST', body: message });
}

/**
 * Each drawing as soon as it is made: the shapes and lines drawn, one IRI a line, a blank line, the SVG. An image of
 * a `--metamodels` folder is named `la-gram-asset:{folder}/{path}`, for rdf2docs to link the site's copy.
 *
 * `opened` is la-gram's own drawing of the view as its page opens. It is sent first, for a view with annotation layers.
 */
async function send(view: string, context: string | null, drawn: string[], svg: string, opened?: string): Promise<void> {
  const query = new URLSearchParams({ view, context: context ?? '' });
  if (opened !== undefined) await fetch(`opened?${query}`, { method: 'POST', body: opened });
  await fetch(`drawing?${query}`, { method: 'POST', body: `${drawn.join('\n')}\n\n${svg}` });
}

async function main(): Promise<void> {
  const job = (await (await fetch('job.json')).json()) as Job;
  const started = performance.now();
  const since = () => `${Math.round(performance.now() - started)} ms`;
  const store = new ObservableRdfStore(await OxigraphRdfStore.create());
  const { quadCount } = new ModelIO(store).load(await text(job.model), job.name);
  await progress(`model read: ${quadCount} statements, ${since()}`);

  // Each file of the pack is found by every IRI it can be referred to by, the document its name is in among them:
  // `…/presentation-contexts#` for a manifest's `…/presentation-contexts#BackstagePresentationContexts` (the kernel's
  // KReq 3.6).
  const pack = new UploadedAssetSource();
  pack.addFiles(await Promise.all(job.pack.map(async (path) => ({ path, text: await text(`pack/${path}`) }))));
  // The pack has what drawing needs of each language it keeps: the rest of such a language is not asked of the network.
  const packed = [...new Set(job.pack.map((path) => `${META}${path.split('/')[0]}/`))];
  const kept: AssetSource = { kind: 'uploaded', fetch: async () => null, claims: (iri) => packed.some((base) => iri.startsWith(base)) };
  // The folders given with --metamodels, each indexed as one upload, its paths under its number: a later folder stands
  // for an IRI in place of an earlier one, as a later upload does. Asked first, as la-gram asks an upload first.
  const folders = new UploadedAssetSource();
  for (const folder of job.metamodels ?? []) {
    // A document that cannot be read is reported, and the views are drawn with the rest.
    const read = await Promise.allSettled(folder.documents.map(async (path) => ({
      path: `${folder.folder}/${path}`, text: await text(served(`${folder.folder}/${path}`)),
    })));
    const documents: { path: string; text: string }[] = [];
    for (const result of read) {
      if (result.status === 'fulfilled') documents.push(result.value);
      else errors.push(`--metamodels: ${String(result.reason)}`);
    }
    folders.addFiles([...documents, ...folder.images.map((path) => ({ path: `${folder.folder}/${path}` }))]);
  }
  if (job.metamodels?.length) {
    given = folders;
    claimedBases = [...new Set(job.metamodels.flatMap((folder) => folder.claimed ?? []).flatMap(spellings))];
  }
  const source = new ChainedAssetSource([
    folders,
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
    palettes.set(context, withFolderImages(new SparqlPaletteGenerator(store).generatePalette(undefined, {
      metamodelIris: metamodels.map((m) => m.metamodelIri),
      defaultNotationSetIris: metamodels.flatMap((m) => (m.notationSetIri ? [m.notationSetIri] : [])),
      preferredLanguage: job.language,
      ...(context ? { presentationContextIri: context } : {}),
    })));
  }

  await progress(`palettes for ${job.contexts.length} presentation contexts, ${since()}`);

  // la-gram reads the notation's pictures and line ends from the kernel's copy, served here, laid out as
  // meta.linked.archi publishes them: the page drawn makes no request elsewhere. The drawing published names each at its
  // published IRI, as the site's pages name the notation's pictures.
  const local = new URL('assets/', location.href).href;
  const views = new OxigraphViewManager(store);
  const host = document.getElementById('host')!;
  const written = (svg: SVGSVGElement) => new XMLSerializer().serializeToString(svg).split(local).join(META).split(SERVED).join(ASSET);
  for (const [n, { iri: viewIri, layers: layerIris, shown }] of job.views.entries()) {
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
    const layers = new ViewLayers(layerIris, nodes, links);
    if (!layers.complete) {
      errors.push(`${viewIri}: too many annotation layers highlight the same elements to draw every combination of them. ` +
        'With some of these layers shown, an element looks as with the one on top');
    }
    for (const [index, context] of job.contexts.entries()) {
      try {
        const palette = palettes.get(context)!;
        const draw = async (set: LayerSet) => {
          const svg = await renderCompleteDiagramPreview(host, {
            store, modelIri: view.modelIri ?? '', viewIri, palette, label: view.label,
            language: job.language, resolveAsset: (path) => local + path, overlays: layers.irisOf(set),
          });
          // An image whose address was refused (imageAddress) has none: it is not drawn.
          if (given) {
            for (const image of svg.querySelectorAll('image')) {
              if (!image.getAttribute('href') && !image.getAttributeNS(XLINK, 'href')) image.remove();
            }
          }
          return svg;
        };
        const publish = (svg: SVGSVGElement) => publishable(svg, viewIri, context, `d${index}-`, nodes, links, palette, store, job.language);
        let svg = await draw([]);
        let opened: SVGSVGElement | undefined;
        if (layerIris.length) {
          const drawings = new Map([['', svg]]);
          let reported = performance.now();
          for (const set of layers.sets) {
            drawings.set(keyOf(set), await draw(set));
            if (performance.now() - reported < REPORT_AFTER) continue;
            await progress(`${viewIri}: ${drawings.size} of ${layers.sets.length + 1} drawings with its annotation layers, ${since()}`);
            reported = performance.now();
          }
          const open = isEmpty(svg) ? layers.all : shown;
          if (index === 0) opened = drawings.get(keyOf(open)) ?? (await draw(open));
          svg = layers.merge(drawings, open);
          if (opened) publish(opened);
        }
        const drawn = publish(svg);
        await send(viewIri, context, drawn, written(svg), opened && written(opened));
      } catch (error) {
        errors.push(`${viewIri}${context ? ` (${context})` : ''}: ${String(error)}`);
      }
    }
  }
  host.replaceChildren();
  await progress(`${job.views.length} views drawn, ${since()}`);
  if (refused.size) {
    await progress(`not asked of the network, being under a --metamodels folder's metamodel: ${[...refused].sort().join(', ')}`);
  }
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
  // Where la-gram read a glyph from is an address of this page, which means nothing in the site.
  for (const glyph of svg.querySelectorAll('[data-glyph]')) glyph.removeAttribute('data-glyph');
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
    if (!concept) continue;
    const name = labelOf(store as never, concept, language);
    // One visual, and one more for each look that the annotation layers give it (layers.ts).
    for (const visual of element.querySelectorAll(':scope > .djs-visual')) {
      const typeIri = visual.querySelector('[data-type-iri]')?.getAttribute('data-type-iri') ?? undefined;
      const type = typeIri ? typeLabels.get(typeIri) : undefined;
      const anchor = svg.ownerDocument.createElementNS(svg.namespaceURI, 'a');
      anchor.setAttribute('href', PAGE + concept);
      anchor.setAttributeNS(XLINK, 'xlink:href', PAGE + concept);
      const title = svg.ownerDocument.createElementNS(svg.namespaceURI, 'title');
      title.textContent = type && name ? `${name} — ${type}` : name || type || '';
      anchor.append(title, ...visual.childNodes);
      visual.append(anchor);
    }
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
