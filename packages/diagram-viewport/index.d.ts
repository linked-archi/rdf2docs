export interface DiagramBounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface DiagramViewport {
  fit(): void;
  actualSize(): void;
  zoomIn(): void;
  zoomOut(): void;
  /**
   * Shows one of the drawings. `bounds` is the area that the drawing covers from now on, for a drawing of which a part
   * is shown or hidden. Without it, the drawing keeps its area, which is its `viewBox` at first. A viewport that is
   * fitted to the drawing is fitted again. Otherwise it keeps its zoom and its place.
   */
  showDrawing(svg: SVGSVGElement, bounds?: DiagramBounds): void;
  /** Returns the area that the drawing shown covers. */
  fullBounds(): DiagramBounds;
  focusElement(element: SVGGraphicsElement): boolean;
  destroy(): void;
}

/** The host supplies a sized viewport and SVGs that fill its width and height. */
export default function mountDiagramViewport(
  host: HTMLElement,
  drawings: readonly SVGSVGElement[],
  options?: { onZoom?: (percent: number) => void },
): DiagramViewport;
