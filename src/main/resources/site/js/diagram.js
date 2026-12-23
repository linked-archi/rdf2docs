/* The published diagram page's controls, presentation variants and links. */
(function () {
  'use strict';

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

    // The drawing sets a natural height up to the screen's limit.
    function size() {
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
      viewport.showDrawing(drawing);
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
      if (element && viewport.focusElement(element)) box.scrollIntoView({ block: 'center' });
    }
    size();
    viewport.fit();
    focusTarget();
    window.addEventListener('hashchange', focusTarget);
  }

  document.addEventListener('DOMContentLoaded', () => document.querySelectorAll('.diagram-wrap').forEach(init));
})();
