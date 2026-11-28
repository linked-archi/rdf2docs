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
  showDrawing(svg: SVGSVGElement): void;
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
