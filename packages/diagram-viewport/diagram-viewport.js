/* SVG viewport controls shared by rdf2docs and the workspace. */
(function () {
  'use strict';

  const ZOOM_STEP = 1.25;
  const MIN_SCALE = 0.05;
  const MAX_SCALE = 8;

  function mountDiagramViewport(host, drawings, { onZoom } = {}) {
    const win = host.ownerDocument.defaultView;
    const controller = new win.AbortController();
    const originals = new Map(drawings.map(svg => {
      const { x, y, width, height } = svg.viewBox.baseVal;
      if (width <= 0 || height <= 0) throw new Error('A diagram needs a positive SVG viewBox.');
      return [svg, { x, y, width, height }];
    }));
    // The area that each drawing covers. A caller that shows or hides a part of a drawing gives it another one.
    const areas = new Map(originals);
    let drawing = drawings[0];
    if (!drawing) throw new Error('A diagram viewport needs an SVG drawing.');
    let viewBox = originals.get(drawing);
    let lastSize;
    let fitted = true;

    function rect() {
      const { left, top } = host.getBoundingClientRect();
      return {
        left: left + host.clientLeft, top: top + host.clientTop,
        width: host.clientWidth, height: host.clientHeight,
      };
    }

    function centred(x, y, width, height) {
      return { x: x - width / 2, y: y - height / 2, width, height };
    }

    function apply() {
      const { x, y, width, height } = viewBox;
      drawing.setAttribute('viewBox', `${x} ${y} ${width} ${height}`);
      if (lastSize) onZoom?.(Math.round(100 * lastSize.width / width));
    }

    function fullBounds() {
      return { ...areas.get(drawing) };
    }

    function fit() {
      fitted = true;
      const size = rect();
      if (!size.width || !size.height) return;
      lastSize = size;
      const full = fullBounds();
      const scale = Math.min(1, size.width / full.width, size.height / full.height);
      viewBox = centred(full.x + full.width / 2, full.y + full.height / 2, size.width / scale, size.height / scale);
      apply();
    }

    function actualSize() {
      if (!lastSize) return;
      fitted = false;
      viewBox = centred(viewBox.x + viewBox.width / 2, viewBox.y + viewBox.height / 2, lastSize.width, lastSize.height);
      apply();
    }

    function zoomAt(factor, clientX, clientY) {
      if (!lastSize) return;
      const area = rect();
      const scale = lastSize.width / viewBox.width;
      const nextScale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * factor));
      const fractionX = (clientX - area.left) / lastSize.width;
      const fractionY = (clientY - area.top) / lastSize.height;
      const width = viewBox.width * scale / nextScale;
      const height = viewBox.height * scale / nextScale;
      fitted = false;
      viewBox = {
        x: viewBox.x + fractionX * (viewBox.width - width),
        y: viewBox.y + fractionY * (viewBox.height - height),
        width, height,
      };
      apply();
    }

    function zoomCentre(factor) {
      const area = rect();
      zoomAt(factor, area.left + area.width / 2, area.top + area.height / 2);
    }

    function pan(dx, dy) {
      if (!lastSize) return;
      fitted = false;
      viewBox = {
        ...viewBox,
        x: viewBox.x - dx * viewBox.width / lastSize.width,
        y: viewBox.y - dy * viewBox.height / lastSize.height,
      };
      apply();
    }

    function resize() {
      const size = rect();
      if (!size.width || !size.height) return;
      if (fitted || !lastSize) {
        fit();
        return;
      }
      if (size.width === lastSize.width && size.height === lastSize.height) return;
      const scale = lastSize.width / viewBox.width;
      lastSize = size;
      viewBox = centred(viewBox.x + viewBox.width / 2, viewBox.y + viewBox.height / 2,
        size.width / scale, size.height / scale);
      apply();
    }

    function showDrawing(svg, bounds) {
      if (!originals.has(svg)) throw new Error('The drawing is outside this diagram viewport.');
      if (bounds) {
        const { x, y, width, height } = bounds;
        if (!(width > 0 && height > 0)) throw new Error('A diagram needs bounds with a positive width and height.');
        areas.set(svg, { x, y, width, height });
      }
      drawing = svg;
      if (fitted) fit();
      else apply();
    }

    function focusElement(element) {
      if (!lastSize || !drawing.contains(element)) return false;
      const area = rect();
      const target = element.getBoundingClientRect();
      if (!target.width && !target.height) return false;
      const scale = lastSize.width / viewBox.width;
      const x = viewBox.x + (target.left - area.left + target.width / 2) / scale;
      const y = viewBox.y + (target.top - area.top + target.height / 2) / scale;
      const width = target.width / scale;
      const height = target.height / scale;
      const padding = Math.max(width, height) * 1.5 + 40;
      const focusedScale = Math.min(1.5, lastSize.width / (width + 2 * padding),
        lastSize.height / (height + 2 * padding));
      fitted = false;
      viewBox = centred(x, y, lastSize.width / focusedScale, lastSize.height / focusedScale);
      apply();
      return true;
    }

    function listen(type, handler, options = {}) {
      host.addEventListener(type, handler, { ...options, signal: controller.signal });
    }

    listen('wheel', event => {
      event.preventDefault();
      if (!event.ctrlKey && Math.abs(event.deltaX) > Math.abs(event.deltaY) * 1.5) {
        pan(-event.deltaX, -event.deltaY);
        return;
      }
      const unit = event.deltaMode === 1 ? 0.05 : event.deltaMode === 2 ? 0.5 : event.ctrlKey ? 0.01 : 0.0015;
      zoomAt(Math.exp(-event.deltaY * unit), event.clientX, event.clientY);
    }, { passive: false });

    const pointers = new Map();
    let dragged = false;
    let start;
    let pinch;
    const distance = (first, second) => Math.hypot(first.clientX - second.clientX, first.clientY - second.clientY);
    listen('pointerdown', event => {
      if (event.pointerType === 'mouse' && event.button !== 0) return;
      pointers.set(event.pointerId, event);
      if (pointers.size === 1) {
        start = event;
        dragged = false;
      }
      if (pointers.size === 2) pinch = distance(...pointers.values());
    });
    listen('pointermove', event => {
      const previous = pointers.get(event.pointerId);
      if (!previous) return;
      pointers.set(event.pointerId, event);
      if (pointers.size === 2 && pinch !== undefined) {
        const nextDistance = distance(...pointers.values());
        const [first, second] = pointers.values();
        if (pinch > 0) zoomAt(nextDistance / pinch,
          (first.clientX + second.clientX) / 2, (first.clientY + second.clientY) / 2);
        pinch = nextDistance;
        dragged = true;
        return;
      }
      if (!dragged && start && distance(event, start) < 4) return;
      if (!dragged) {
        dragged = true;
        host.classList.add('dragging');
        host.setPointerCapture(event.pointerId);
      }
      pan(event.clientX - previous.clientX, event.clientY - previous.clientY);
    });

    function endPointer(event) {
      pointers.delete(event.pointerId);
      if (pointers.size < 2) pinch = undefined;
      if (!pointers.size) {
        host.classList.remove('dragging');
        start = undefined;
      }
    }
    listen('pointerup', endPointer);
    listen('pointercancel', endPointer);
    listen('lostpointercapture', endPointer);
    listen('pointerleave', event => {
      if (!host.hasPointerCapture(event.pointerId)) endPointer(event);
    });
    listen('click', event => {
      if (dragged && event.detail) {
        event.preventDefault();
        event.stopPropagation();
        dragged = false;
      }
    }, { capture: true });
    listen('dblclick', event => {
      if (event.composedPath().some(target => target.localName === 'a')) return;
      event.preventDefault();
      zoomAt(1.6, event.clientX, event.clientY);
    });
    listen('keydown', event => {
      if (event.altKey || event.ctrlKey || event.metaKey) return;
      switch (event.key) {
        case '+':
        case '=': zoomCentre(ZOOM_STEP); break;
        case '-':
        case '_': zoomCentre(1 / ZOOM_STEP); break;
        case '0': fit(); break;
        case '1': actualSize(); break;
        case 'ArrowLeft': pan(60, 0); break;
        case 'ArrowRight': pan(-60, 0); break;
        case 'ArrowUp': pan(0, 60); break;
        case 'ArrowDown': pan(0, -60); break;
        default: return;
      }
      event.preventDefault();
    });

    const observer = win.ResizeObserver ? new win.ResizeObserver(resize) : undefined;
    observer?.observe(host);
    fit();

    return {
      fit, actualSize, showDrawing, fullBounds, focusElement,
      zoomIn: () => zoomCentre(ZOOM_STEP),
      zoomOut: () => zoomCentre(1 / ZOOM_STEP),
      destroy() {
        controller.abort();
        observer?.disconnect();
        for (const id of pointers.keys()) {
          if (host.hasPointerCapture(id)) host.releasePointerCapture(id);
        }
        pointers.clear();
        host.classList.remove('dragging');
        for (const [svg, { x, y, width, height }] of originals) {
          svg.setAttribute('viewBox', `${x} ${y} ${width} ${height}`);
        }
      },
    };
  }

  if (typeof module === 'object' && module.exports) module.exports = mountDiagramViewport;
  else window.rdf2docsDiagramViewport = mountDiagramViewport;
})();
