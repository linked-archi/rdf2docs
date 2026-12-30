/* The published diagram page's controls, presentation variants, annotation layers and links. */
(function () {
  'use strict';

  /** Where the browser keeps what the reader last did with each annotation layer: `shown` or `hidden`, by its IRI. */
  const REMEMBERED_LAYERS = 'rdf2docs-annotations';

  /** Returns the numbers of the annotation layers that a mark of a drawing names, such as `0 2`. */
  const layersIn = (element, mark) => (element.getAttribute(mark) ?? '').split(' ').filter(Boolean);

  /**
   * Shows the given annotation layers in a drawing, by number, and hides the others. The marks that name the layer of
   * each part are described in scripts/la-gram-renderer/layers.ts.
   *
   * Returns the area of what is shown. Returns undefined if the drawing has no layers, or if it holds nothing but
   * annotations and none is shown.
   */
  function showLayers(svg, shown) {
    const allShown = layers => layers.every(layer => shown.has(layer));
    svg.querySelectorAll('[data-overlay]').forEach(annotation => {
      annotation.classList.toggle('hidden', !allShown(layersIn(annotation, 'data-overlay')));
    });
    // What the layers highlight has a visual for each look they give it. The one that names the most layers is shown.
    const highlighted = new Set([...svg.querySelectorAll('[data-highlight]')].map(visual => visual.parentNode));
    highlighted.forEach(element => {
      const looks = [...element.querySelectorAll(':scope > .djs-visual')]
        .map(visual => ({ visual, layers: layersIn(visual, 'data-highlight') }));
      const look = looks.filter(({ layers }) => allShown(layers))
        .reduce((best, next) => (best && best.layers.length >= next.layers.length ? best : next), undefined);
      looks.forEach(({ visual }) => visual.classList.toggle('hidden', visual !== look?.visual));
    });
    const areas = ['data-box', ...[...shown].map(layer => 'data-box-' + layer)]
      .filter(name => svg.hasAttribute(name))
      .map(name => svg.getAttribute(name).split(' ').map(Number));
    if (!areas.length) return undefined;
    const x = Math.min(...areas.map(area => area[0]));
    const y = Math.min(...areas.map(area => area[1]));
    const bounds = {
      x, y,
      width: Math.max(...areas.map(area => area[0] + area[2])) - x,
      height: Math.max(...areas.map(area => area[1] + area[3])) - y,
    };
    const background = svg.querySelector(':scope > rect');
    if (background) Object.entries(bounds).forEach(([name, value]) => background.setAttribute(name, value));
    return bounds;
  }

  /** Takes out of a drawing the parts that are hidden, the marks of its layers, and the definitions nothing uses. */
  function removeHidden(svg) {
    svg.querySelectorAll('.hidden').forEach(part => part.remove());
    [svg, ...svg.querySelectorAll('[data-overlay], [data-highlight]')].forEach(element => {
      [...element.attributes].filter(({ name }) => /^data-(overlay|highlight|box)\b/.test(name))
        .forEach(({ name }) => element.removeAttribute(name));
    });
    let unused;
    do {
      const used = new Set([...svg.querySelectorAll('*')].flatMap(element => [...element.attributes])
        .flatMap(({ value }) => [...value.matchAll(/#([\w-]+)/g)].map(match => match[1])));
      unused = [...svg.querySelectorAll('defs > [id]')].filter(definition => !used.has(definition.id));
      unused.forEach(definition => definition.remove());
    } while (unused.length);
  }

  function rememberedLayers() {
    try {
      const remembered = JSON.parse(localStorage.getItem(REMEMBERED_LAYERS));
      return remembered && typeof remembered === 'object' ? remembered : {};
    } catch { return {}; /* storage is optional */ }
  }

  function init(wrap) {
    const box = wrap.querySelector('.diagram');
    const variants = [...box.querySelectorAll('svg.la-diagram')];
    if (!variants.length) return;
    const zoomLabel = wrap.querySelector('.zoom');
    box.tabIndex = 0;
    let drawing = variants[0];
    const viewport = window.rdf2docsDiagramViewport(box, variants, {
      onZoom: percent => { if (zoomLabel) zoomLabel.textContent = percent + '%'; },
    });

    // The drawing sets a natural height up to the screen's limit. In full screen, the screen gives the height.
    function size() {
      if (document.fullscreenElement === wrap) return;
      const { width, height } = viewport.fullBounds();
      const natural = height * Math.min(1, (box.clientWidth || 800) / width);
      box.style.height = Math.round(Math.max(260, Math.min(window.innerHeight * 0.78, natural + 4))) + 'px';
    }

    wrap.addEventListener('click', event => {
      const button = event.target.closest('[data-zoom]');
      if (!button) return;
      switch (button.dataset.zoom) {
        case 'in': viewport.zoomIn(); break;
        case 'out': viewport.zoomOut(); break;
        case '1': viewport.actualSize(); break;
        case 'full':
          if (document.fullscreenElement) document.exitFullscreen();
          else wrap.requestFullscreen?.();
          break;
        default: viewport.fit();
      }
    });
    document.addEventListener('fullscreenchange', () => {
      if (document.fullscreenElement === wrap) box.style.height = '';
      else size();
      setTimeout(viewport.fit, 50);
    });

    // One tick box for each annotation layer. A layer opens as the reader last left it, in this view or in another
    // one, and before that as the site was made. A view that holds nothing but annotations opens with all of them.
    const ticks = [...wrap.querySelectorAll('.layers input')];
    const remembered = drawing.hasAttribute('data-box') ? rememberedLayers() : {};
    ticks.forEach(tick => {
      const last = remembered[tick.value];
      tick.checked = last ? last === 'shown' : tick.defaultChecked;
    });
    function showTicked() {
      const shown = new Set(ticks.filter(tick => tick.checked).map(tick => tick.dataset.layer));
      viewport.showDrawing(drawing, showLayers(drawing, shown));
    }
    ticks.forEach(tick => tick.addEventListener('change', () => {
      showTicked();
      size();
      try {
        localStorage.setItem(REMEMBERED_LAYERS,
          JSON.stringify({ ...rememberedLayers(), [tick.value]: tick.checked ? 'shown' : 'hidden' }));
      } catch { /* storage is optional */ }
    }));
    showTicked();

    // Only the active presentation carries the IRI fragments as DOM ids.
    const select = wrap.querySelector('select.context');
    function show(index) {
      drawing = variants[index] ?? variants[0];
      variants.forEach(svg => {
        const active = svg === drawing;
        svg.classList.toggle('hidden', !active);
        svg.querySelectorAll('[data-frag]').forEach(element => {
          if (active) element.id = element.getAttribute('data-frag');
          else element.removeAttribute('id');
        });
      });
      showTicked();
      window.rdf2docsTree?.refreshPlaced();
    }
    if (select) {
      select.addEventListener('change', () => {
        show(Number(select.selectedOptions[0].dataset.variant));
        try { localStorage.setItem('rdf2docs-context', select.value); } catch { /* storage is optional */ }
      });
      let remembered;
      try { remembered = localStorage.getItem('rdf2docs-context'); } catch { /* storage is optional */ }
      if (remembered != null && remembered !== select.value && [...select.options].some(option => option.value === remembered)) {
        select.value = remembered;
        select.dispatchEvent(new Event('change'));
      }
    }
    const names = wrap.querySelector('input.names');
    names?.addEventListener('change', () => box.classList.toggle('names', names.checked));

    const legend = wrap.querySelectorAll('.legend [data-type]');
    legend.forEach(item => {
      item.addEventListener('click', () => {
        const active = !item.classList.contains('on');
        legend.forEach(other => other.classList.remove('on'));
        box.querySelectorAll('.highlight').forEach(element => element.classList.remove('highlight'));
        if (active) {
          item.classList.add('on');
          drawing.querySelectorAll('[data-type-iri="' + CSS.escape(item.dataset.type) + '"]')
            .forEach(element => element.classList.add('highlight'));
        }
      });
    });

    const download = wrap.querySelector('[data-download]');
    download?.addEventListener('click', () => {
      const svg = drawing.cloneNode(true);
      const { x, y, width, height } = viewport.fullBounds();
      svg.setAttribute('viewBox', `${x} ${y} ${width} ${height}`);
      svg.setAttribute('width', width);
      svg.setAttribute('height', height);
      svg.removeAttribute('style');
      svg.classList.remove('hidden');
      if (ticks.length) removeHidden(svg);
      // A drawing links the site's copies of a --metamodels folder's images, and each shape links its page, relative
      // to the page. The file saved is opened elsewhere, so each such link is given its full address. A link within
      // the drawing (#…) is kept, and so is one that is not an address.
      const XLINK = 'http://www.w3.org/1999/xlink';
      const absolute = value => {
        if (value.startsWith('#')) return value;
        try { return new URL(value, location.href).href; } catch { return value; }
      };
      svg.querySelectorAll('image, a').forEach(element => {
        const href = element.getAttribute('href');
        if (href) element.setAttribute('href', absolute(href));
        const xlink = element.getAttributeNS(XLINK, 'href');
        if (xlink) element.setAttributeNS(XLINK, 'xlink:href', absolute(xlink));
      });
      const xml = new XMLSerializer().serializeToString(svg);
      const blob = new Blob(['<?xml version="1.0" encoding="UTF-8"?>\n' + xml], { type: 'image/svg+xml' });
      const link = document.createElement('a');
      link.href = URL.createObjectURL(blob);
      link.download = (document.title || 'diagram').replace(/[^\w.-]+/g, '_') + '.svg';
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    });

    function focusTarget() {
      const id = location.hash && decodeURIComponent(location.hash.slice(1));
      const element = id && drawing.querySelector('[id="' + CSS.escape(id) + '"]');
      // A link to an annotation shows its layer. This is not remembered, because the reader did not choose it.
      const annotation = element && element.closest('[data-overlay].hidden');
      if (annotation) {
        const layers = layersIn(annotation, 'data-overlay');
        ticks.filter(tick => layers.includes(tick.dataset.layer)).forEach(tick => { tick.checked = true; });
        showTicked();
        // The place of the annotation is measured in a drawing that is fitted to the new height.
        size();
        viewport.fit();
      }
      if (element && viewport.focusElement(element)) box.scrollIntoView({ block: 'center' });
    }
    size();
    viewport.fit();
    focusTarget();
    window.addEventListener('hashchange', focusTarget);
  }

  document.addEventListener('DOMContentLoaded', () => document.querySelectorAll('.diagram-wrap').forEach(init));
})();
