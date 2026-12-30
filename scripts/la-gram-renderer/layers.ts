/**
 * Puts the annotation layers of a view into one drawing, in which a page shows any of them by hiding the rest.
 *
 * An annotation layer is an `arch-vis:Overlay` of the model. It holds annotations, which are notes, shapes and lines
 * drawn over a diagram, and highlights, which are styles laid over what is in the diagram. la-gram draws a view with
 * the layers that it is told to draw. `ViewLayers` says which sets of layers to have it draw, and merges the drawings:
 *
 * - An annotation is marked `data-overlay` with the number of its layer, and is shown while that layer is.
 * - An element or a line that layers highlight has a further `.djs-visual` for each look they give it, marked
 *   `data-highlight` with the numbers of the layers that give it. The page shows the visual that names the most layers,
 *   all of them shown, and the unmarked visual when there is none.
 * - `data-box` is the size of the diagram without its annotations, and `data-box-0`, `data-box-1` and so on its size
 *   with one layer. The size to show is the box around the boxes of the diagram and of the layers shown. A view that
 *   holds nothing but annotations has no `data-box`.
 *
 * What is hidden when the page opens has the class `hidden`. A layer is known by its number in the list of the view's
 * layers, whose first is the one drawn on top.
 */
import type { LinkInfo, NodeInfo } from '@linked.archi/kernel/model-manager/interfaces.js';

type Item = NodeInfo | LinkInfo;

/** One set of layers, by number, in ascending order. */
export type LayerSet = readonly number[];

const SVG = 'http://www.w3.org/2000/svg';

/**
 * Most drawings made of a view for one presentation, besides one for each layer and one with all of them. Seven layers
 * that highlight the same element need 128. A view that needs more is drawn without the other combinations.
 */
const MOST_DRAWINGS = 128;

/**
 * The parts of a highlight that leave an element's outline as it is. Any other part, such as another shape, may move
 * the ends of the lines on the element.
 */
const KEEPS_OUTLINE = new Set([
  'fillColor', 'gradient', 'lineColor', 'lineWidth', 'borderStyle', 'fontName', 'fontSize', 'fontStyle', 'fontColor',
  'textAlignment', 'textPosition', 'iconColor', 'image', 'imagePosition',
]);

/** Names a set of layers in a mark, such as `0 2`. */
export const keyOf = (layers: LayerSet): string => layers.join(' ');

/** Whether a drawing shows nothing at all. la-gram gives such a drawing a size of 140 by 140. */
export const isEmpty = (svg: SVGSVGElement): boolean => !svg.querySelector('g.djs-group');

/** Every set that can be made of the layers given, the empty one included. */
function setsOf(layers: LayerSet): LayerSet[] {
  return layers.reduce<LayerSet[]>((sets, layer) => [...sets, ...sets.map((set) => [...set, layer])], [[]]);
}

/** The layers of both sets. */
const together = (a: LayerSet, b: LayerSet): LayerSet => [...new Set([...a, ...b])].sort((x, y) => x - y);

export class ViewLayers {
  /** The sets of layers to draw the view with, besides the empty set, which is the diagram alone. */
  readonly sets: readonly LayerSet[];
  /**
   * Whether an element has a look for every combination of the layers that highlight it. If not, because that would take
   * too many drawings, it has one for each layer and one for all of them together.
   */
  readonly complete: boolean;

  /**
   * @param iris The view's layers, the one on top first.
   * @param nodes The view's nodes, by the IRIs that the canvas names them with (`data-element-id`).
   * @param links The view's lines, likewise.
   */
  constructor(
    private readonly iris: readonly string[],
    private readonly nodes: ReadonlyMap<string, NodeInfo>,
    private readonly links: ReadonlyMap<string, LinkInfo>,
  ) {
    const items = [...new Set<Item>([...nodes.values(), ...links.values()])];
    const wanted = (complete: boolean) => {
      const sets = new Map<string, LayerSet>();
      const add = (set: LayerSet) => { if (set.length) sets.set(keyOf(set), set); };
      add(this.all);
      this.all.forEach((layer) => add([layer]));
      for (const item of items) {
        // The look with every layer that changes an item is in the drawing with all layers.
        for (const layers of this.looksOf(item, complete).slice(0, -1)) add(together(this.needs(item), layers));
      }
      return [...sets.values()];
    };
    const tooMany = (sets: number) => sets > MOST_DRAWINGS + iris.length + 1;
    const every = items.some((item) => tooMany(2 ** this.changes(item).length)) ? undefined : wanted(true);
    this.complete = every !== undefined && !tooMany(every.length);
    this.sets = this.complete ? every! : wanted(false);
  }

  /** All layers of the view. */
  get all(): LayerSet {
    return this.iris.map((_iri, layer) => layer);
  }

  /** The IRIs of a set of layers, as la-gram is told which to draw. */
  irisOf(set: LayerSet): string[] {
    return set.map((layer) => this.iris[layer]!);
  }

  private numbersOf(iris: readonly (string | undefined)[]): LayerSet {
    return this.all.filter((layer) => iris.includes(this.iris[layer]));
  }

  /** A node or a line with all that it ends on, through any number of lines. */
  private reach(item: Item, found = new Set<Item>()): Set<Item> {
    if (found.has(item)) return found;
    found.add(item);
    if ('linkIri' in item) {
      for (const iri of [item.sourceNodeIri, item.targetNodeIri]) {
        const end = this.nodes.get(iri) ?? this.links.get(iri);
        if (end) this.reach(end, found);
      }
    }
    return found;
  }

  /**
   * The layers without which la-gram does not draw a node or a line: its own and, for a line, those of its ends. In a
   * model that keeps to core-vis that is one layer at most, because a line is in the layer of its end.
   */
  private needs(item: Item): LayerSet {
    return this.numbersOf([...this.reach(item)].map((one) => one.overlay));
  }

  /**
   * The other layers that may change how a node or a line is drawn: those that highlight it and, for a line, those that
   * may give another outline to what it ends on.
   */
  private changes(item: Item): LayerSet {
    const iris = Object.keys(item.overlayAppearances ?? {});
    for (const end of this.reach(item)) {
      if (end === item || 'linkIri' in end) continue;
      for (const [iri, look] of Object.entries(end.overlayAppearances ?? {})) {
        if (Object.keys(look).some((part) => !KEEPS_OUTLINE.has(part))) iris.push(iri);
      }
    }
    const needs = this.needs(item);
    return this.numbersOf(iris).filter((layer) => !needs.includes(layer));
  }

  /** The sets of layers for which a node or a line may have a look of its own, the smallest first. */
  private looksOf(item: Item, complete: boolean): LayerSet[] {
    const changes = this.changes(item);
    const sets = complete || changes.length < 2 ? setsOf(changes) : [[], ...changes.map((layer) => [layer]), changes];
    return sets.sort((a, b) => a.length - b.length);
  }

  /** The node or the line that a part of a drawing shows. */
  private itemOf(element: Element | null): Item | undefined {
    const id = element?.getAttribute('data-element-id') ?? '';
    return this.nodes.get(id) ?? this.links.get(id);
  }

  /**
   * Merges the drawings of the view into one.
   *
   * @param drawings The drawing with each of the `sets`, and with none, by the name of the set (`keyOf`). They are not
   *   changed.
   * @param shown The layers that are shown when the page opens.
   */
  merge(drawings: ReadonlyMap<string, SVGSVGElement>, shown: LayerSet): SVGSVGElement {
    const alone = drawings.get('')!;
    const all = drawings.get(keyOf(this.all))!;
    if (isEmpty(all)) return alone.cloneNode(true) as SVGSVGElement;
    // Without its annotations, a view that holds nothing else has no drawing to put them into.
    const annotationsOnly = isEmpty(alone);
    const svg = (annotationsOnly ? all : alone).cloneNode(true) as SVGSVGElement;
    const root = svg.querySelector('g.djs-group')!.parentElement!;
    if (annotationsOnly) for (const group of root.querySelectorAll(':scope > g.djs-group')) group.remove();

    const found = [...this.addAnnotations(root, all), ...this.addLooks(svg, drawings)];
    const marked = this.all.filter((layer) => found.includes(layer));
    if (!marked.length) return svg;
    if (!annotationsOnly) svg.setAttribute('data-box', alone.getAttribute('viewBox')!);
    for (const layer of marked) {
      // A layer that shows nothing by itself, which core-vis does not allow, holds a line on another layer's annotation.
      const one = drawings.get(keyOf([layer]))!;
      svg.setAttribute(`data-box-${layer}`, (isEmpty(one) ? all : one).getAttribute('viewBox')!);
    }
    shareDefinitions(svg, [...drawings.values()]);
    show(svg, shown);
    return svg;
  }

  /**
   * Puts the annotations of every layer after the diagram, in la-gram's order, which the drawing with all layers has.
   * Returns the layers that have any.
   */
  private addAnnotations(root: Element, all: SVGSVGElement): LayerSet {
    const layersOf = (group: Element) => {
      const item = this.itemOf(group.querySelector(':scope > g.djs-element'));
      return item ? this.needs(item) : [];
    };
    const found = new Set<number>();
    for (const group of all.querySelectorAll('g.djs-group')) {
      const layers = layersOf(group);
      const container = group.parentElement!.closest('g.djs-group');
      // What is inside an annotation of the same layer comes with that annotation.
      if (!layers.length || (container && keyOf(layersOf(container)) === keyOf(layers))) continue;
      const copy = group.cloneNode(true) as Element;
      // core-vis has a node in the layer of its container. In a model that breaks this rule, what is in another layer
      // is put after the diagram by itself, and what is part of the diagram is there already: here it is a picture.
      for (const nested of copy.querySelectorAll('g.djs-group')) {
        const own = layersOf(nested);
        if (!own.length) nested.querySelector(':scope > g.djs-element')?.removeAttribute('data-element-id');
        else if (keyOf(own) !== keyOf(layers)) nested.remove();
      }
      copy.setAttribute('data-overlay', keyOf(layers));
      root.append(copy);
      layers.forEach((layer) => found.add(layer));
    }
    return [...found];
  }

  /**
   * Gives each element and line that layers highlight a visual for each look they give it, as la-gram drew it. Returns
   * the layers that change any.
   */
  private addLooks(svg: SVGSVGElement, drawings: ReadonlyMap<string, SVGSVGElement>): LayerSet {
    const elements = new Map([...drawings].map(([key, drawing]) => [key, byId(drawing)]));
    const found = new Set<number>();
    for (const element of svg.querySelectorAll('g.djs-element')) {
      const item = this.itemOf(element);
      const sets = item ? this.looksOf(item, this.complete) : [];
      if (!item || sets.length < 2) continue;
      const needs = this.needs(item);
      const looks: { layers: LayerSet; visual: Element }[] = [];
      for (const layers of sets) {
        const key = keyOf(layers === sets.at(-1) ? this.all : together(needs, layers));
        const visual = elements.get(key)?.get(element.getAttribute('data-element-id')!)?.querySelector(':scope > .djs-visual');
        // A look that the page would show for these layers anyway is not repeated.
        if (visual && lookFor(looks, layers)?.visual.outerHTML !== visual.outerHTML) looks.push({ layers, visual });
      }
      if (looks.length < 2) continue;
      const visuals = looks.map(({ layers, visual }) => {
        const copy = visual.cloneNode(true) as Element;
        if (layers.length) copy.setAttribute('data-highlight', keyOf(layers));
        layers.forEach((layer) => found.add(layer));
        return copy;
      });
      element.querySelector(':scope > .djs-visual')!.replaceWith(...visuals);
    }
    return [...found];
  }
}

/** The elements and lines of a drawing, by the IRIs that the canvas names them with. */
function byId(svg: SVGSVGElement): Map<string, Element> {
  return new Map([...svg.querySelectorAll('g.djs-element')].map((element) => [element.getAttribute('data-element-id')!, element]));
}

/**
 * Returns the look that a page shows with these layers: the one that names the most of them and no other layer, and the
 * first of several. The page's script chooses in the same way (`site/js/diagram.js`).
 */
function lookFor<T extends { layers: LayerSet }>(looks: readonly T[], shown: LayerSet): T | undefined {
  return looks
    .filter(({ layers }) => layers.every((layer) => shown.includes(layer)))
    .reduce<T | undefined>((best, look) => (best && best.layers.length >= look.layers.length ? best : look), undefined);
}

/** Hides what is in a layer that is not shown, and gives the drawing the size of what is. */
function show(svg: SVGSVGElement, shown: LayerSet): void {
  const layersIn = (element: Element, mark: string) => (element.getAttribute(mark) ?? '').split(' ').filter(Boolean).map(Number);
  for (const annotation of svg.querySelectorAll('[data-overlay]')) {
    annotation.classList.toggle('hidden', !layersIn(annotation, 'data-overlay').every((layer) => shown.includes(layer)));
  }
  for (const element of new Set([...svg.querySelectorAll('[data-highlight]')].map((visual) => visual.parentElement!))) {
    const looks = [...element.querySelectorAll(':scope > .djs-visual')].map((visual) => ({ layers: layersIn(visual, 'data-highlight'), visual }));
    const look = lookFor(looks, shown);
    for (const { visual } of looks) visual.classList.toggle('hidden', visual !== look?.visual);
  }
  const boxes = ['data-box', ...shown.map((layer) => `data-box-${layer}`)]
    .flatMap((name) => (svg.hasAttribute(name) ? [svg.getAttribute(name)!.split(' ').map(Number)] : []));
  if (!boxes.length) return;
  const x = Math.min(...boxes.map((box) => box[0]!));
  const y = Math.min(...boxes.map((box) => box[1]!));
  const width = Math.max(...boxes.map((box) => box[0]! + box[2]!)) - x;
  const height = Math.max(...boxes.map((box) => box[1]! + box[3]!)) - y;
  svg.setAttribute('viewBox', `${x} ${y} ${width} ${height}`);
  const background = svg.querySelector(':scope > rect');
  for (const [name, value] of Object.entries({ x, y, width, height })) {
    if (name === 'width' || name === 'height') svg.setAttribute(name, String(value));
    background?.setAttribute(name, String(value));
  }
}

/**
 * Puts the definitions that the merged drawing uses, such as arrowheads and shades, at its start, each once. la-gram
 * defines a shade in the shape that uses it. If that shape is hidden, it is taken out of the drawing that a reader
 * saves, and the shade would be gone for the shapes that stay. la-gram names a definition by what it draws, so two of
 * one name are the same.
 */
function shareDefinitions(svg: SVGSVGElement, drawings: readonly SVGSVGElement[]): void {
  const definitions = new Map<string, Element>();
  for (const drawing of drawings) {
    for (const definition of drawing.querySelectorAll('defs > [id]')) {
      if (!definitions.has(definition.id)) definitions.set(definition.id, definition);
    }
  }
  for (const defs of svg.querySelectorAll('defs')) defs.remove();
  const used = new Set<string>();
  const use = (text: string) => {
    for (const [, id] of text.matchAll(/#([\w-]+)/g)) {
      const definition = definitions.get(id!);
      if (!definition || used.has(id!)) continue;
      used.add(id!);
      use(definition.outerHTML);
    }
  };
  use(svg.outerHTML);
  if (!used.size) return;
  const defs = svg.ownerDocument.createElementNS(SVG, 'defs');
  defs.append(...[...definitions].flatMap(([id, definition]) => (used.has(id) ? [definition.cloneNode(true)] : [])));
  svg.prepend(defs);
}
