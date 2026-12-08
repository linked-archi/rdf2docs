/* rdf2docs — text and structured filters for the model tree. */
(function () {
  'use strict';

  var DEFAULT_FIELDS = ['names', 'types', 'iris'];
  var FIELDS = [
    ['names', 'Names', 'name'], ['types', 'Types and folders', 'type'], ['iris', 'IRIs', 'IRI'],
    ['definitions', 'Definitions', 'definition'], ['values', 'Property values', 'property value']
  ];
  var GROUPS = [
    ['element', 'Elements', 'elements'], ['relationship', 'Relationships', 'relationships'],
    ['view', 'Views', 'views'], ['unclassified', 'Unclassified', 'unclassified']
  ];
  var VIEWS = { diagram: 'Diagram views', catalog: 'Catalog views', matrix: 'Matrix views' };
  var TESTS = [['any', 'has a value'], ['is', 'is'], ['contains', 'contains'], ['none', 'has no value']];
  var FIELD_KEY = 'rdf2docs-tree-search-fields';

  function words(value) { return value.toLowerCase().trim().split(/\s+/).filter(Boolean); }
  function esc(value) { return window.rdf2docs.escapeHtml(String(value)).replace(/"/g, '&quot;'); }
  function valueOf(entry) { return Array.isArray(entry) ? entry[0] : entry; }
  function labelOf(entry) { return Array.isArray(entry) ? entry[1] : entry; }
  function typeLabel(data, key) { return key && data.types[key] ? data.types[key][0] : 'Untyped'; }
  function readFields() {
    try {
      var saved = JSON.parse(localStorage.getItem(FIELD_KEY));
      var known = FIELDS.filter(function (field) { return Array.isArray(saved) && saved.includes(field[0]); });
      if (known.length) return new Set(known.map(function (field) { return field[0]; }));
    } catch (e) { /* storage unavailable */ }
    return new Set(DEFAULT_FIELDS);
  }
  function typeOptions(data) {
    var labels = new Map();
    var groups = GROUPS.map(function (group) {
      var counts = new Map();
      data.models.forEach(function (model) {
        model[group[2]].forEach(function (item) {
          var key = group[0] === 'view' ? item[4] : item[3] || '';
          counts.set(key, (counts.get(key) || 0) + 1);
        });
      });
      var options = Array.from(counts, function (entry) {
        var key = group[0] + ':' + entry[0];
        var label = group[0] === 'view' ? VIEWS[entry[0]] : typeLabel(data, entry[0]);
        labels.set(key, label);
        return { key: key, label: label, count: entry[1] };
      }).sort(function (a, b) { return a.label.localeCompare(b.label); });
      return { label: group[1], options: options };
    });
    return { labels: labels, groups: groups };
  }

  window.rdf2docsTreeFilter = function (host, data, factsUrl, onChange) {
    var fields = readFields(), selectedTypes = new Set(), conditions = [];
    var inNoView = false, withFindings = false, facts, load, types, properties;
    var records = new WeakMap(), propertyText = new WeakMap(), valueOptions = new Map();
    var query = [], timer;

    host.innerHTML = '<div class="tree-search">' +
      '<input class="filter-input" type="search" aria-label="Search model tree" autocomplete="off">' +
      '<button class="btn filter-toggle" type="button" aria-controls="tree-filter-options" aria-expanded="false">Filters</button></div>' +
      '<div class="filter-chips" hidden></div>' +
      '<div class="tree-filter-options" id="tree-filter-options" role="region" aria-label="Filter options" hidden>' +
      '<fieldset><legend>Look for words in</legend>' +
      FIELDS.map(function (field) {
        return '<label><input type="checkbox" data-field="' + field[0] + '"> ' + field[1] + '</label>';
      }).join('') + '</fieldset>' +
      '<fieldset><legend>Show only</legend><div class="fact-options" aria-live="polite"></div>' +
      '<input type="search" class="type-search" aria-label="Filter types" placeholder="Filter types…">' +
      '<div class="filter-types"></div></fieldset>' +
      '<fieldset><legend>Properties</legend><div class="property-conditions"></div>' +
      '<button class="btn" type="button" data-add-condition disabled>Add a condition</button></fieldset>' +
      '<div class="filter-actions"><button class="btn" type="button" data-reset>Reset</button>' +
      '<button class="btn" type="button" data-done>Done</button></div></div>';

    var input = host.querySelector('.filter-input'), toggle = host.querySelector('.filter-toggle');
    var options = host.querySelector('.tree-filter-options'), chips = host.querySelector('.filter-chips');
    var typeList = host.querySelector('.filter-types'), typeSearch = host.querySelector('.type-search');
    var propertyList = host.querySelector('.property-conditions'), addCondition = host.querySelector('[data-add-condition]');

    function loadFacts() {
      if (load) return load;
      var status = host.querySelector('.fact-options');
      status.textContent = 'Loading filter data…';
      load = new Promise(function (resolve, reject) {
        var script = document.createElement('script');
        script.src = factsUrl;
        script.onload = function () { window.LA_TREE_SEARCH ? resolve(window.LA_TREE_SEARCH) : reject(); };
        script.onerror = reject;
        document.head.appendChild(script);
      }).then(function (modelFacts) {
        facts = { values: modelFacts.values, labels: modelFacts.properties,
          inViews: new Set(modelFacts.inViews), findings: new Set(modelFacts.findings) };
        status.innerHTML = '<label><input type="checkbox" data-no-view> In no view</label>' +
          (facts.findings.size ? '<label><input type="checkbox" data-findings> With findings</label>' : '');
        addCondition.disabled = false;
        refreshFields();
      }).catch(function () {
        load = null;
        status.textContent = 'Property and view data could not be loaded.';
      });
      return load;
    }

    function showOptions(open) {
      options.hidden = !open;
      toggle.setAttribute('aria-expanded', String(open));
      if (!open) return;
      if (!types) {
        types = typeOptions(data);
        typeList.innerHTML = types.groups.filter(function (group) { return group.options.length; }).map(function (group) {
          return '<details open><summary>' + group.label + '</summary>' + group.options.map(function (item) {
            return '<label><input type="checkbox" data-type-key="' + esc(item.key) + '"><span>' + esc(item.label) +
              '</span><small>' + item.count + '</small></label>';
          }).join('') + '</details>';
        }).join('');
      }
      loadFacts();
      options.querySelector('input:not(:disabled)').focus();
    }
    function refreshFields() {
      var checked = FIELDS.filter(function (field) { return fields.has(field[0]); }).map(function (field) { return field[2]; });
      input.placeholder = 'Filter by ' + (checked.length === 1 ? checked[0] : checked.slice(0, -1).join(', ') + ' or ' + checked.at(-1)) + '…';
      options.querySelectorAll('[data-field]').forEach(function (box) {
        box.checked = fields.has(box.dataset.field);
        var needsFacts = box.dataset.field === 'definitions' || box.dataset.field === 'values';
        box.disabled = (needsFacts && !facts) || (box.checked && fields.size === 1);
      });
    }
    function complete(condition) {
      return condition.property !== '' &&
        (condition.test === 'any' || condition.test === 'none' ||
          (condition.test === 'is' ? condition.valueSelected : condition.value.trim() !== ''));
    }
    function refreshChips() {
      var items = [];
      if (inNoView) items.push(['no-view', 'In no view']);
      if (withFindings) items.push(['findings', 'With findings']);
      selectedTypes.forEach(function (key) { items.push(['type:' + key, types.labels.get(key)]); });
      conditions.forEach(function (condition, index) {
        if (!complete(condition)) return;
        var test = TESTS.find(function (item) { return item[0] === condition.test; })[1];
        var value = condition.test === 'is' ? condition.valueLabel : condition.value.trim();
        items.push(['property:' + index, facts.labels[condition.property] + ' ' + test + (value ? ' ' + value : '')]);
      });
      chips.hidden = items.length === 0;
      var count = items.length;
      toggle.textContent = count ? 'Filters (' + count + ')' : 'Filters';
      chips.innerHTML = items.map(function (item) {
        return '<button class="chip" type="button" data-remove-filter="' + esc(item[0]) + '" title="' + esc('Remove ' + item[1]) +
          '" aria-label="' + esc('Remove ' + item[1]) + '"><span>' + esc(item[1]) + '</span> ×</button>';
      }).join('') + (count ? '<button class="btn" type="button" data-clear>Clear</button>' : '');
    }
    function chooseProperties() {
      if (properties) return properties;
      var counts = Array(facts.labels.length).fill(0);
      Object.values(facts.values).forEach(function (own) {
        Object.keys(own).forEach(function (key) { counts[key]++; });
      });
      properties = facts.labels.map(function (label, key) { return { label: label, key: key, count: counts[key] }; })
        .sort(function (a, b) { return a.label.localeCompare(b.label); });
      return properties;
    }
    function chooseValues(key) {
      if (!valueOptions.has(key)) {
        var counts = new Map();
        Object.values(facts.values).forEach(function (own) {
          var seen = new Set();
          (own[key] || []).forEach(function (entry) {
            var value = valueOf(entry);
            if (seen.has(value)) return;
            seen.add(value);
            if (!counts.has(value)) counts.set(value, { value: value, label: labelOf(entry), count: 0 });
            counts.get(value).count++;
          });
        });
        valueOptions.set(key, Array.from(counts.values()).sort(function (a, b) {
          return b.count - a.count || a.label.localeCompare(b.label);
        }).slice(0, 50));
      }
      return valueOptions.get(key);
    }
    function option(value, label, selected) {
      return '<option value="' + esc(value) + '"' + (selected ? ' selected' : '') + '>' + esc(label) + '</option>';
    }
    function renderConditions() {
      propertyList.innerHTML = conditions.map(function (condition, index) {
        var valueInput = '';
        if (condition.test === 'is' && condition.property !== '') {
          valueInput = '<select data-value aria-label="Property value">' + option('', 'Choose a value…', false) +
            chooseValues(condition.property).map(function (entry, i) {
              return option(i, entry.label + ' (' + entry.count + ')', condition.valueSelected && entry.value === condition.value);
            }).join('') + '</select>';
        } else if (condition.test === 'contains') {
          valueInput = '<input type="search" data-value aria-label="Property value" placeholder="Words to match…" value="' + esc(condition.value) + '">';
        }
        return '<div class="property-condition" data-condition="' + index + '">' +
          '<select data-property aria-label="Property">' + option('', 'Choose a property…', false) +
          chooseProperties().map(function (item) {
            return option(item.key, item.label + ' (' + item.count + ')', String(item.key) === condition.property);
          }).join('') + '</select>' +
          '<button class="btn" type="button" data-remove-condition aria-label="Remove property condition">×</button>' +
          '<select data-test aria-label="Property test">' + TESTS.map(function (item) {
            return option(item[0], item[1], item[0] === condition.test);
          }).join('') + '</select>' + valueInput + '</div>';
      }).join('');
    }
    function changed() {
      clearTimeout(timer);
      query = words(input.value);
      refreshChips();
      onChange();
    }
    function queue(value) {
      clearTimeout(timer);
      if (!value.trim()) changed();
      else timer = setTimeout(changed, 250);
    }
    function clear(resetFields) {
      selectedTypes.clear();
      conditions = [];
      inNoView = withFindings = false;
      options.querySelectorAll('[data-type-key],[data-no-view],[data-findings]').forEach(function (box) { box.checked = false; });
      if (resetFields) { fields = new Set(DEFAULT_FIELDS); saveFields(); }
      renderConditions();
      changed();
    }
    function saveFields() {
      try { localStorage.setItem(FIELD_KEY, JSON.stringify(Array.from(fields))); } catch (e) { /* storage unavailable */ }
      refreshFields();
    }
    toggle.addEventListener('click', function () { showOptions(options.hidden); });
    input.addEventListener('input', function (e) { if (!e.isComposing) queue(input.value); });
    input.addEventListener('compositionend', function () { queue(input.value); });
    host.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target.matches('input[type=search]') && e.target !== typeSearch && !e.isComposing) changed();
      if (e.key === 'Escape' && !options.hidden) { showOptions(false); toggle.focus(); }
    });
    host.closest('#model-tree').addEventListener('keydown', function (e) {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') { e.preventDefault(); input.focus(); input.select(); }
    });
    document.addEventListener('click', function (e) {
      if (!options.hidden && !e.target.closest('#model-tree')) showOptions(false);
    });
    typeSearch.addEventListener('input', function () {
      var search = words(typeSearch.value);
      typeList.querySelectorAll('details').forEach(function (group) {
        var count = 0;
        group.querySelectorAll('label').forEach(function (label) {
          label.hidden = !search.every(function (word) { return label.textContent.toLowerCase().includes(word); });
          if (!label.hidden) count++;
        });
        group.hidden = count === 0;
        if (search.length && count) group.open = true;
      });
    });
    options.addEventListener('change', function (e) {
      var control = e.target, group = control.closest('[data-condition]');
      if (control.dataset.field) {
        if (control.checked) fields.add(control.dataset.field); else fields.delete(control.dataset.field);
        saveFields();
      } else if (control.dataset.typeKey) {
        if (control.checked) selectedTypes.add(control.dataset.typeKey); else selectedTypes.delete(control.dataset.typeKey);
      } else if (control.matches('[data-no-view]')) inNoView = control.checked;
      else if (control.matches('[data-findings]')) withFindings = control.checked;
      else if (group && control.tagName === 'SELECT') {
        var index = Number(group.dataset.condition), condition = conditions[index];
        if (control.matches('[data-value]')) {
          var chosen = control.value === '' ? null : chooseValues(condition.property)[Number(control.value)];
          condition.value = chosen ? chosen.value : '';
          condition.valueLabel = chosen ? chosen.label : '';
          condition.valueSelected = !!chosen;
        } else {
          if (control.matches('[data-property]')) condition.property = control.value;
          else condition.test = control.value;
          condition.value = '';
          condition.valueLabel = '';
          condition.valueSelected = false;
          var selector = control.matches('[data-property]') ? '[data-property]' : '[data-test]';
          renderConditions();
          propertyList.children[index].querySelector(selector).focus();
        }
      } else return;
      changed();
    });
    propertyList.addEventListener('input', function (e) {
      if (!e.target.matches('input[data-value]')) return;
      conditions[Number(e.target.closest('[data-condition]').dataset.condition)].value = e.target.value;
      if (!e.isComposing) queue(e.target.value);
    });
    options.addEventListener('click', function (e) {
      if (e.target.closest('[data-add-condition]')) {
        conditions.push({ property: '', test: 'any', value: '', valueLabel: '', valueSelected: false });
        renderConditions();
        propertyList.lastElementChild.querySelector('select').focus();
      } else if (e.target.closest('[data-remove-condition]')) {
        conditions.splice(Number(e.target.closest('[data-condition]').dataset.condition), 1);
        renderConditions();
        addCondition.focus();
        changed();
      } else if (e.target.closest('[data-reset]')) clear(true);
      else if (e.target.closest('[data-done]')) { showOptions(false); toggle.focus(); }
    });
    chips.addEventListener('click', function (e) {
      var button = e.target.closest('button');
      if (!button) return;
      if (button.matches('[data-clear]')) clear(false);
      else {
        var key = button.dataset.removeFilter;
        if (key === 'no-view') inNoView = options.querySelector('[data-no-view]').checked = false;
        else if (key === 'findings') withFindings = options.querySelector('[data-findings]').checked = false;
        else if (key.startsWith('type:')) {
          selectedTypes.delete(key.slice(5));
          typeList.querySelectorAll('[data-type-key]').forEach(function (box) {
            box.checked = selectedTypes.has(box.dataset.typeKey);
          });
        } else {
          conditions.splice(Number(key.slice(9)), 1);
          renderConditions();
        }
        changed();
      }
      toggle.focus();
    });
    refreshFields();
    if (fields.has('definitions') || fields.has('values')) loadFacts().then(changed);

    function record(node) {
      if (!records.has(node)) {
        var iri = (node.iri || '').toLowerCase();
        var type = node.kind === 'view' ? node.detail : node.typeKey || '';
        var parents = (data.types[type] || [])[2] || [];
        records.set(node, {
          name: node.label.toLowerCase(),
          type: node.kind === 'view' ? VIEWS[type].toLowerCase() : type ? typeLabel(data, type).toLowerCase() : '',
          types: [type].concat(parents).map(function (key) { return node.kind + ':' + key; }),
          iri: iri, local: iri.replace(/[/#]+$/, '').split(/[/#:]/).pop()
        });
      }
      return records.get(node);
    }
    function textOf(own) {
      if (!propertyText.has(own)) {
        var definitions = (own[1] || []).map(labelOf).join('\n').toLowerCase();
        var values = Object.keys(own).filter(function (key) { return key !== '0' && key !== '1'; })
          .flatMap(function (key) { return own[key].map(labelOf); }).join('\n').toLowerCase();
        propertyText.set(own, { definitions: definitions, values: values });
      }
      return propertyText.get(own);
    }
    function holds(condition, own) {
      var values = (own && own[condition.property]) || [];
      if (condition.test === 'any') return values.length > 0;
      if (condition.test === 'none') return values.length === 0;
      if (condition.test === 'is') return values.some(function (value) { return valueOf(value) === condition.value; });
      return values.some(function (value) {
        var text = labelOf(value).toLowerCase();
        return condition.words.every(function (word) { return text.includes(word); });
      });
    }

    function apply(nodes) {
      var rules = conditions.filter(complete).map(function (condition) {
        return Object.assign({}, condition, { words: words(condition.value) });
      });
      var constrained = selectedTypes.size || inNoView || withFindings || rules.length;
      if (!constrained && !query.length) return { nodes: nodes, active: false };
      var terms = query.map(function (word) { return { word: word, fullIri: /[/#:]/.test(word) }; });
      var useNames = fields.has('names'), useTypes = fields.has('types'), useIris = fields.has('iris');
      var useDefinitions = fields.has('definitions'), useValues = fields.has('values');
      var matched = new Set(), matchesSeen = 0;
      function visit(node, above) {
        var branch = node.kind === 'folder' || node.kind === 'model';
        var within = node.kind === 'folder' && useTypes ? above + '\n' + node.label.toLowerCase() : above;
        if (branch) {
          var before = matchesSeen;
          var children = node.children.map(function (child) { return visit(child, within); }).filter(Boolean);
          if (children.length) return Object.assign({}, node, { children: children, detail: String(matchesSeen - before) });
          if (!constrained && terms.every(function (term) {
            return (useNames && node.label.toLowerCase().includes(term.word)) || (useTypes && within.includes(term.word)) ||
              (useIris && (term.fullIri ? record(node).iri : record(node).local).includes(term.word));
          })) {
            matched.add(node.iri || node.folderIri || node.id);
            return Object.assign({}, node, { children: children, detail: '' });
          }
          return null;
        }
        var row = record(node);
        if (selectedTypes.size && !row.types.some(function (key) { return selectedTypes.has(key); })) return null;
        if (inNoView && (node.kind === 'view' || facts.inViews.has(node.iri))) return null;
        if (withFindings && !facts.findings.has(node.iri)) return null;
        var own = facts && Object.hasOwn(facts.values, node.iri) ? facts.values[node.iri] : null;
        if (!rules.every(function (rule) { return holds(rule, own); })) return null;
        var text = own && (useDefinitions || useValues) ? textOf(own) : null;
        var found = terms.every(function (term) {
          var word = term.word;
          return (useNames && row.name.includes(word)) ||
            (useTypes && (row.type.includes(word) || above.includes(word))) ||
            (useIris && (term.fullIri ? row.iri : row.local).includes(word)) ||
            (text && ((useDefinitions && text.definitions.includes(word)) || (useValues && text.values.includes(word))));
        });
        if (!found) return null;
        matched.add(node.iri);
        matchesSeen++;
        return node;
      }
      return { nodes: nodes.map(function (node) { return visit(node, ''); }).filter(Boolean), active: true, count: matched.size };
    }
    return { apply: apply };
  };
})();
