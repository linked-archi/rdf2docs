/* rdf2docs — what every page does: tabs, sortable and filterable tables, collapsible groups, copying, and the
 * diagram's zoom, pan, presentation contexts and names on lines. Plain script, no library: it runs from disk too. */
(function () {
  'use strict';

  // ── Tabs ────────────────────────────────────────────────────────────────
  window.showTab = function (btn, id) {
    var bar = btn.closest('.tabs');
    var scope = bar ? bar.parentElement : document;
    scope.querySelectorAll(':scope > .tab-panel').forEach(function (p) { p.style.display = 'none'; });
    if (bar) bar.querySelectorAll('.tab-btn').forEach(function (b) { b.classList.remove('active'); });
    var panel = document.getElementById(id);
    if (panel) panel.style.display = 'block';
    btn.classList.add('active');
    try { sessionStorage.setItem('rdf2docs-tab:' + location.pathname, btn.textContent.replace(/\s*\(\d+\)$/, '')); } catch (e) { /* storage off */ }
  };

  function restoreTab() {
    // A fragment inside a tab opens that tab; else the tab last chosen on this page.
    var target = location.hash ? document.getElementById(decodeURIComponent(location.hash.slice(1))) : null;
    var panel = target && target.closest('.tab-panel');
    var wanted = null;
    try { wanted = sessionStorage.getItem('rdf2docs-tab:' + location.pathname); } catch (e) { /* storage off */ }
    document.querySelectorAll('.tabs').forEach(function (bar) {
      var buttons = Array.prototype.slice.call(bar.querySelectorAll('.tab-btn'));
      var pick = null;
      if (panel) pick = buttons.filter(function (b) { return (b.getAttribute('onclick') || '').indexOf("'" + panel.id + "'") >= 0; })[0];
      if (!pick && wanted) pick = buttons.filter(function (b) { return b.textContent.replace(/\s*\(\d+\)$/, '') === wanted; })[0];
      if (pick) pick.click();
    });
    if (target) {
      for (var section = target.closest('details'); section; section = section.parentElement.closest('details')) {
        section.open = true;
      }
      target.scrollIntoView({ block: 'center' });
    }
  }

  // ── Sortable tables ─────────────────────────────────────────────────────
  function cellValue(row, i) {
    var cell = row.children[i];
    if (!cell) return '';
    return (cell.getAttribute('data-sort') || cell.textContent || '').trim().toLowerCase();
  }
  function sortTable(table, i, th) {
    var asc = !th.classList.contains('asc');
    table.querySelectorAll('th').forEach(function (h) { h.classList.remove('asc', 'desc'); });
    th.classList.add(asc ? 'asc' : 'desc');
    Array.prototype.forEach.call(table.tBodies, function (body) {
      var rows = Array.prototype.slice.call(body.rows);
      rows.sort(function (a, b) {
        var x = cellValue(a, i), y = cellValue(b, i);
        var nx = parseFloat(x), ny = parseFloat(y);
        var c = (!isNaN(nx) && !isNaN(ny) && String(nx) === x && String(ny) === y) ? nx - ny : x.localeCompare(y);
        return asc ? c : -c;
      });
      rows.forEach(function (r) { body.appendChild(r); });
    });
  }
  function initSortable(root) {
    (root || document).querySelectorAll('table.sortable').forEach(function (table) {
      if (table.dataset.sortReady) return;
      table.dataset.sortReady = '1';
      table.querySelectorAll('thead th').forEach(function (th, i) {
        th.addEventListener('click', function () { sortTable(table, i, th); });
      });
    });
  }

  // ── Filters: an input filters the rows of what it names, and hides the groups left empty ──
  function applyFilter(input) {
    var q = input.value.trim().toLowerCase();
    var scope = document.querySelector(input.getAttribute('data-filter'));
    if (!scope) return;
    scope.querySelectorAll('tbody tr, li.item').forEach(function (row) {
      row.classList.toggle('hidden', !!q && row.textContent.toLowerCase().indexOf(q) < 0);
    });
    // Groups from the inside out, so that an outer group sees what its inner ones show.
    var groups = Array.prototype.slice.call(scope.querySelectorAll('details.group, section.folder-section')).reverse();
    groups.forEach(function (g) {
      var visible = g.querySelectorAll('tbody tr:not(.hidden), li.item:not(.hidden)').length;
      g.classList.toggle('hidden', !!q && visible === 0);
      if (q && visible > 0 && g.tagName === 'DETAILS') g.open = true;
      var count = g.querySelector(':scope > summary .count');
      if (count) {
        if (!count.dataset.total) count.dataset.total = count.textContent;
        count.textContent = q ? visible + '/' + count.dataset.total : count.dataset.total;
      }
    });
  }
  function initFilters() {
    document.querySelectorAll('input[data-filter]').forEach(function (input) {
      input.addEventListener('input', function () { applyFilter(input); });
    });
    document.querySelectorAll('input[data-property-filter]').forEach(function (input) {
      var section = input.closest('details');
      var status = section.querySelector('[role=status]');
      var tables = Array.from(section.querySelectorAll('.property-tables > table'), function (table) {
        return { table: table, rows: Array.from(table.tBodies[0].rows, function (row) {
          var text = Array.from(row.cells, function (cell) { return cell.textContent; });
          // A value's name has the value's IRI as its title, whether the name is a link or not.
          row.querySelectorAll('td a[title], td span[title]').forEach(function (name) { text.push(name.title); });
          return { row: row, text: text.join(' ').toLowerCase() };
        }) };
      });
      input.addEventListener('input', function () {
        var words = input.value.toLowerCase().trim().split(/\s+/).filter(Boolean);
        var total = 0;
        tables.forEach(function (entry) {
          var count = 0;
          entry.rows.forEach(function (entry) {
            entry.row.hidden = !words.every(function (word) { return entry.text.includes(word); });
            if (!entry.row.hidden) count++;
          });
          entry.table.hidden = count === 0;
          total += count;
        });
        status.textContent = !words.length ? '' : total ? total + (total === 1 ? ' property' : ' properties') : 'No matching properties.';
      });
    });
  }

  // ── Side panels ─────────────────────────────────────────────────────────
  function panelPreference(key, value) {
    try {
      if (value === undefined) return localStorage.getItem('rdf2docs-' + key);
      localStorage.setItem('rdf2docs-' + key, value);
    } catch (e) { /* storage unavailable */ }
  }
  function setPanelVisible(panel, visible) {
    panel.hidden = !visible;
    document.querySelectorAll('[data-panel-toggle="' + panel.id + '"]').forEach(function (button) {
      button.setAttribute('aria-expanded', String(visible));
    });
    var handle = document.querySelector('[data-panel-resize="' + panel.id + '"]');
    if (handle) handle.hidden = !visible;
    if (!panel.hasAttribute('data-panel-transient')) {
      var key = panel.id === 'model-tree' ? 'tree-hidden' : panel.id + '-hidden';
      panelPreference(key, visible ? '' : '1');
    }
  }
  function initPanels() {
    document.querySelectorAll('[data-panel-resize]').forEach(function (handle) {
      var panel = document.getElementById(handle.dataset.panelResize);
      var key = panel.id + '-width';
      var direction = handle.hasAttribute('data-left-edge') ? -1 : 1;
      var startX, startWidth;
      function width() { return Math.round(panel.getBoundingClientRect().width); }
      function describeWidth() {
        if (panel.hidden) return;
        var current = width();
        handle.setAttribute('aria-valuenow', Math.round(100 * current / handle.parentElement.clientWidth));
        handle.setAttribute('aria-valuetext', current + ' pixels');
      }
      function updateWidth(value) {
        panel.style.setProperty('--panel-width', Math.max(200, value) + 'px');
        describeWidth();
      }
      var savedWidth = Number(panelPreference(key));
      if (savedWidth > 0) updateWidth(savedWidth);
      var hideKey = panel.id === 'model-tree' ? 'tree-hidden' : panel.id + '-hidden';
      setPanelVisible(panel, !panel.hidden && panelPreference(hideKey) !== '1');
      new ResizeObserver(describeWidth).observe(panel);
      handle.addEventListener('pointerdown', function (e) {
        if (e.button !== 0 || !e.isPrimary) return;
        startX = e.clientX;
        startWidth = width();
        handle.setPointerCapture(e.pointerId);
        document.body.classList.add('panel-resizing');
        e.preventDefault();
      });
      handle.addEventListener('pointermove', function (e) {
        if (handle.hasPointerCapture(e.pointerId)) updateWidth(startWidth + direction * (e.clientX - startX));
      });
      handle.addEventListener('lostpointercapture', function () {
        document.body.classList.remove('panel-resizing');
        panelPreference(key, width());
      });
      handle.addEventListener('keydown', function (e) {
        if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
        updateWidth(width() + direction * (e.key === 'ArrowLeft' ? -20 : 20));
        panelPreference(key, width());
        e.preventDefault();
      });
      handle.addEventListener('dblclick', function () {
        panel.style.removeProperty('--panel-width');
        panelPreference(key, '');
      });
    });
    document.addEventListener('click', function (e) {
      var button = e.target.closest('[data-panel-toggle],[data-panel-close]');
      if (!button) return;
      var panel = document.getElementById(button.dataset.panelToggle || button.dataset.panelClose);
      setPanelVisible(panel, button.dataset.panelToggle ? panel.hidden : false);
      if (button.dataset.panelClose) {
        var opener = document.querySelector('[data-panel-toggle="' + panel.id + '"]');
        if (opener) opener.focus();
      }
    });
  }
  initPanels();

  // ── Expand and collapse every group in a scope ──
  function initGroupButtons() {
    document.addEventListener('click', function (e) {
      var b = e.target.closest('[data-expand],[data-collapse]');
      if (!b) return;
      e.preventDefault();
      var open = b.hasAttribute('data-expand');
      var scope = document.querySelector(b.getAttribute(open ? 'data-expand' : 'data-collapse'));
      if (scope) scope.querySelectorAll('details').forEach(function (d) { d.open = open; });
    });
  }

  // ── Copy ──
  async function copyText(text, container) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch (e) { /* try the selection-based clipboard API */ }
    var focused = document.activeElement;
    var field = document.createElement('textarea');
    field.value = text;
    field.className = 'copy-buffer';
    field.readOnly = true;
    container.appendChild(field);
    field.select();
    try { return document.execCommand('copy'); }
    catch (e) { return false; }
    finally {
      field.remove();
      if (focused) focused.focus({ preventScroll: true });
    }
  }

  function initCopy() {
    document.addEventListener('click', async function (e) {
      var b = e.target.closest('button.copy');
      if (!b) return;
      var text = b.getAttribute('data-copy') || '';
      if (await copyText(text, document.body) && b.textContent !== '✓') {
        var label = b.textContent;
        b.textContent = '✓';
        setTimeout(function () { b.textContent = label; }, 900);
      }
    });
  }

  // ── The resource's Turtle preview ──────────────────────────────────────
  function initFactsPreview() {
    var opener = document.querySelector('[data-open-facts]');
    if (!opener) return;
    var dialog = document.getElementById(opener.getAttribute('aria-controls'));
    var content = dialog.querySelector('.turtle-dialog-content');
    var pane = dialog.querySelector('pre');
    var code = dialog.querySelector('code');
    var fullText = code.textContent, text = fullText;
    var graphData = dialog.querySelector('[data-facts-graph-data]');
    var picker = dialog.querySelector('[data-facts-graph-picker]');
    var empty = dialog.querySelector('.turtle-empty');
    var input = dialog.querySelector('input[type=search]');
    var steps = dialog.querySelectorAll('[data-match-step]');
    var status = dialog.querySelector('[data-match-status]');
    var copyStatus = dialog.querySelector('[data-copy-status]');
    var copyButton = dialog.querySelector('[data-copy-facts]');
    var fullButton = dialog.querySelector('[data-facts-fullscreen]');
    var query = null, matches = [], active = -1, timer;

    function isExpanded() {
      return document.fullscreenElement === content || dialog.classList.contains('turtle-dialog-expanded');
    }
    function updateFullscreenButton() {
      fullButton.textContent = isExpanded() ? 'Exit full screen' : 'Full screen';
    }
    async function exitFullscreen() {
      dialog.classList.remove('turtle-dialog-expanded');
      if (document.fullscreenElement === content) await document.exitFullscreen().catch(function () {});
      updateFullscreenButton();
    }
    document.addEventListener('fullscreenchange', updateFullscreenButton);
    fullButton.addEventListener('click', async function () {
      if (isExpanded()) {
        exitFullscreen();
        return;
      }
      if (document.fullscreenEnabled && content.requestFullscreen) {
        try {
          await content.requestFullscreen();
          if (!dialog.open) exitFullscreen();
          return;
        } catch (e) { /* expand within the window */ }
      }
      if (dialog.open) {
        dialog.classList.add('turtle-dialog-expanded');
        updateFullscreenButton();
      }
    });

    function selectMatch(index) {
      if (!matches.length) return;
      if (active >= 0) matches[active].classList.remove('current');
      active = (index + matches.length) % matches.length;
      var match = matches[active];
      match.classList.add('current');
      var bounds = match.getBoundingClientRect();
      var top = pane.getBoundingClientRect().top + pane.clientTop;
      var bottom = top + pane.clientHeight;
      if (bounds.top < top) pane.scrollTop += bounds.top - top;
      else if (bounds.bottom > bottom) pane.scrollTop += bounds.bottom - bottom;
      status.textContent = (active + 1) + ' of ' + matches.length;
    }
    function search(refresh) {
      clearTimeout(timer);
      var term = input.value.trim();
      if (!refresh && term === query) return false;
      query = term;
      var match = query ? new RegExp(query.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi') : null;
      code.innerHTML = highlight(text, match);
      matches = code.querySelectorAll('mark');
      active = -1;
      steps.forEach(function (b) { b.disabled = matches.length < 2; });
      status.textContent = text && query && !matches.length ? 'No matches' : '';
      selectMatch(0);
      return true;
    }

    function initGraphPicker() {
      if (!graphData) return;
      var source = JSON.parse(graphData.textContent);
      graphData = null;
      if (!source.graphs.length) return;
      var list = picker.querySelector('.turtle-graph-list');
      var count = picker.querySelector('[data-facts-graph-count]');
      var all = picker.querySelector('[data-facts-graphs-all]');
      var none = picker.querySelector('[data-facts-graphs-none]');
      var boxes = source.graphs.map(function (graph) {
        var label = document.createElement('label');
        var name = document.createElement('span');
        var box = document.createElement('input');
        name.textContent = graph.label;
        if (graph.iri) label.title = graph.iri;
        box.type = 'checkbox';
        box.checked = true;
        label.append(box, name);
        list.append(label);
        return box;
      });

      function updateSelection() {
        var selected = new Set();
        boxes.forEach(function (box, index) { if (box.checked) selected.add(index); });
        var size = selected.size;
        count.textContent = size + '/' + boxes.length;
        var next = size === boxes.length ? fullText : source.blocks.filter(function (block) {
          return block.graphs.some(function (graph) { return selected.has(graph); });
        }).map(function (block) { return block.text; }).join('\n');
        if (next === text) return;
        text = next;
        pane.hidden = !text;
        empty.hidden = !!text;
        copyButton.disabled = !text;
        copyStatus.textContent = '';
        pane.scrollTop = 0;
        search(true);
      }

      function setAll(checked) {
        boxes.forEach(function (box) { box.checked = checked; });
        updateSelection();
      }

      list.addEventListener('change', updateSelection);
      all.addEventListener('click', function () { setAll(true); });
      none.addEventListener('click', function () { setAll(false); });
      picker.hidden = false;
      count.textContent = boxes.length + '/' + boxes.length;
    }

    opener.addEventListener('click', function () {
      if (dialog.open) return;
      initGraphPicker();
      dialog.showModal();
      copyStatus.textContent = '';
      search();
      input.select();
    });
    dialog.addEventListener('close', async function () {
      clearTimeout(timer);
      await exitFullscreen();
      if (!dialog.open) opener.focus({ preventScroll: true });
    });
    input.addEventListener('input', function () {
      clearTimeout(timer);
      timer = setTimeout(search, 120);
    });
    dialog.addEventListener('keydown', function (e) {
      if (e.isComposing) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        if (isExpanded()) exitFullscreen();
        else dialog.close();
      } else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        input.focus();
        input.select();
      } else if (e.key === 'Enter' && e.target === input) {
        e.preventDefault();
        if (!search()) selectMatch(active + (e.shiftKey ? -1 : 1));
      }
    });
    steps.forEach(function (b) {
      b.addEventListener('click', function () {
        if (!search()) selectMatch(active + Number(b.dataset.matchStep));
      });
    });
    copyButton.addEventListener('click', async function () {
      var selectedText = text;
      var copied = await copyText(selectedText, content);
      if (text === selectedText) copyStatus.textContent = copied ? 'Copied' : 'Could not copy. Select the Turtle text to copy it.';
    });
  }

  // ── View switches: buttons in a .seg show one of several blocks ──
  function initSeg() {
    document.querySelectorAll('.seg[data-switch]').forEach(function (seg) {
      var buttons = seg.querySelectorAll('button[data-show]');
      buttons.forEach(function (b) {
        b.addEventListener('click', function () {
          buttons.forEach(function (o) {
            o.classList.toggle('on', o === b);
            var block = document.querySelector(o.getAttribute('data-show'));
            if (block) block.classList.toggle('hidden', o !== b);
          });
          try { localStorage.setItem('rdf2docs-seg:' + seg.getAttribute('data-switch'), b.getAttribute('data-show')); } catch (e) { /* storage off */ }
        });
      });
      var remembered = null;
      try { remembered = localStorage.getItem('rdf2docs-seg:' + seg.getAttribute('data-switch')); } catch (e) { /* storage off */ }
      var pick = remembered && seg.querySelector('button[data-show="' + remembered + '"]');
      if (pick) pick.click();
    });
  }

  // ── Index: a folder's section, from the tree or the header's Folders menu (index.html#sec-…) ──
  window.selectFolder = function (secId) {
    var target = document.getElementById(secId);
    if (!target) return;
    var seg = document.querySelector('.seg [data-show="#by-folder"]');
    var byFolder = document.getElementById('by-folder');
    if (seg && byFolder && byFolder.classList.contains('hidden')) seg.click();
    document.querySelectorAll('#by-folder > section').forEach(function (s) { s.classList.toggle('hidden', s !== target && !s.contains(target)); });
    target.classList.remove('hidden');
    for (var d = target; d; d = d.parentElement && d.parentElement.closest('details')) if (d.tagName === 'DETAILS') d.open = true;
    target.querySelectorAll(':scope > details').forEach(function (d) { d.open = true; });
    var all = document.getElementById('show-all');
    if (all) all.classList.remove('hidden');
    target.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };
  window.showAll = function () {
    document.querySelectorAll('#by-folder > section').forEach(function (s) { s.classList.remove('hidden'); });
    var all = document.getElementById('show-all');
    if (all) all.classList.add('hidden');
  };
  function openFolderFromHash() {
    var id = location.hash ? decodeURIComponent(location.hash.slice(1)) : '';
    if (id.indexOf('sec-') === 0 && document.getElementById(id)) window.selectFolder(id);
  }
  window.addEventListener('hashchange', openFolderFromHash);

  // ── Chips: a row of type chips filters the rows of a scope by type ──
  function initChips() {
    document.querySelectorAll('.chips[data-scope]').forEach(function (chips) {
      var scope = document.querySelector(chips.getAttribute('data-scope'));
      if (!scope) return;
      chips.addEventListener('click', function (e) {
        var chip = e.target.closest('.chip[data-type]');
        if (!chip) return;
        chip.classList.toggle('off');
        var off = Array.prototype.map.call(chips.querySelectorAll('.chip.off'), function (c) { return c.getAttribute('data-type'); });
        scope.querySelectorAll('[data-row-type]').forEach(function (row) {
          row.classList.toggle('type-off', off.indexOf(row.getAttribute('data-row-type')) >= 0);
          row.style.display = row.classList.contains('type-off') ? 'none' : '';
        });
      });
    });
  }

  document.addEventListener('DOMContentLoaded', function () {
    initSortable();
    initFilters();
    initGroupButtons();
    initCopy();
    initFactsPreview();
    initSeg();
    initChips();
    openFolderFromHash();
    restoreTab();
  });
  // ── Highlighting Turtle, TriG and SPARQL ───────────────────────────────
  var TOKENS = /(#[^\n]*)|(<[^<>"{}|^`\\\s]*>)|("""[\s\S]*?"""|'''[\s\S]*?'''|"(?:[^"\\\n]|\\.)*"|'(?:[^'\\\n]|\\.)*')|(@[a-zA-Z]+(?:-[a-zA-Z0-9]+)*|\^\^)|([?$][A-Za-z_]\w*)|\b(PREFIX|BASE|SELECT|CONSTRUCT|DESCRIBE|ASK|WHERE|FILTER|OPTIONAL|UNION|GRAPH|DISTINCT|REDUCED|ORDER|BY|GROUP|LIMIT|OFFSET|COUNT|SUM|MIN|MAX|AVG|SAMPLE|GROUP_CONCAT|AS|BIND|VALUES|NOT|EXISTS|MINUS|SERVICE|FROM|NAMED|HAVING|DESC|ASC|STR|LANG|REGEX|CONTAINS|STRSTARTS|COALESCE|IF|BOUND|ISIRI|ISLITERAL|true|false|a)\b|((?:[A-Za-z][\w.-]*)?:(?:[\w-](?:[\w.-]*[\w-])?)?)|(-?\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?\b)/g;
  var CLASSES = [null, 'tok-com', 'tok-iri', 'tok-lit', 'tok-lang', 'tok-var', 'tok-kw', 'tok-pn', 'tok-num'];
  function escapeHtml(s) { return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }
  /** Highlight syntax and wrap each match of a global expression, even across token boundaries. */
  function highlight(text, mark) {
    var out = '', last = 0, token, match;
    function advanceMatch() {
      if (!mark) return;
      do {
        match = mark.exec(text);
        if (!match || match[0]) return;
        mark.lastIndex++;
      } while (true);
    }
    function appendText(from, to, cls) {
      if (from >= to) return;
      var html = escapeHtml(text.slice(from, to));
      out += cls ? '<span class="' + cls + '">' + html + '</span>' : html;
    }
    function appendToken(from, to, cls) {
      while (from < to && match && match.index < to) {
        if (from <= match.index) {
          appendText(from, match.index, cls);
          out += '<mark>';
          from = match.index;
        }
        var end = match.index + match[0].length;
        var stop = Math.min(end, to);
        appendText(from, stop, cls);
        from = stop;
        if (stop === end) {
          out += '</mark>';
          advanceMatch();
        }
      }
      appendText(from, to, cls);
    }
    if (mark) mark.lastIndex = 0;
    advanceMatch();
    TOKENS.lastIndex = 0;
    while ((token = TOKENS.exec(text)) !== null) {
      appendToken(last, token.index);
      var cls = null;
      for (var i = 1; i < CLASSES.length; i++) if (token[i] !== undefined) { cls = CLASSES[i]; break; }
      last = token.index + token[0].length;
      appendToken(token.index, last, cls);
    }
    appendToken(last, text.length);
    return out;
  }

  window.rdf2docs = { initSortable: initSortable, highlight: highlight, escapeHtml: escapeHtml, applyFilter: applyFilter,
    setPanelVisible: setPanelVisible };
})();
