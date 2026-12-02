// Capture only: read the live DOM without cloning custom elements, clicking or changing the page.
// Preserve open shadow controls and live checked/selected state; exclude executable and form content.
(function () {
  'use strict';
  var nodes = 0, size = 0, chunks = [], selectedControls = [];
  var MAX_NODES = 50000, MAX_DEPTH = 128, MAX_CHARS = 2097152;
  var voidTags = /^(area|base|br|col|embed|hr|img|input|link|meta|param|source|track|wbr)$/;
  function escape(value) {
    return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }
  function append(value) {
    size += value.length;
    if (size > MAX_CHARS) throw new Error('capture-limit');
    chunks.push(value);
  }
  function visit(node, depth, inBenefitsSheet) {
    if (++nodes > MAX_NODES || depth > MAX_DEPTH) throw new Error('capture-limit');
    if (node.nodeType === 3) { append(escape(node.nodeValue || '')); return; }
    if (node.nodeType !== 1) return;
    var tag = node.localName.toLowerCase();
    if (/^(script|style|noscript)$/.test(tag)) return;
    inBenefitsSheet = inBenefitsSheet || node.getAttribute('data-testid') === 'card-selector-sheet';
    if (inBenefitsSheet && tag === 'input' && node.type === 'radio' && node.checked) selectedControls.push(node.id);
    append('<' + tag);
    for (var i = 0; i < node.attributes.length; i++) {
      var attribute = node.attributes[i], name = attribute.name.toLowerCase();
      if (name === 'value' || name === 'checked' || name === 'selected' || name.indexOf('on') === 0 ||
          name.indexOf('data-milestone-') === 0) continue;
      append(' ' + attribute.name + '="' + escape(attribute.value) + '"');
    }
    if (node === document.documentElement) append(' data-milestone-snapshot="open-shadow-v1"');
    if (tag === 'input' && /^(radio|checkbox)$/.test(node.type) && node.checked) append(' checked');
    if (tag === 'option' && node.selected) append(' selected');
    append('>');
    if (voidTags.test(tag)) return;
    if (tag !== 'textarea') {
      for (var child = node.firstChild; child; child = child.nextSibling) visit(child, depth + 1, inBenefitsSheet);
      if (node.shadowRoot) {
        append('<div data-milestone-shadow-root="open">');
        for (var shadow = node.shadowRoot.firstChild; shadow; shadow = shadow.nextSibling) visit(shadow, depth + 1, inBenefitsSheet);
        append('</div>');
      }
    }
    if (node === document.documentElement) publicScriptReferences();
    append('</' + tag + '>');
  }
  // Diagnostic references only: no fetch, query value, session data or new page interaction.
  function publicScriptReferences() {
    if (location.origin !== 'https://secure.chase.com' && location.origin !== 'https://chaseoffers.chase.com') return;
    var entries = performance.getEntriesByType('resource'), seen = [], limited = entries.length > 512;
    for (var i = 0; i < Math.min(entries.length, 512); i++) {
      var entry = entries[i];
      if (entry.initiatorType !== 'script' || typeof entry.name !== 'string' || entry.name.length > 2048) continue;
      var url;
      try { url = new URL(entry.name); } catch (_) { continue; }
      if (url.protocol !== 'https:' || url.port || url.username || url.password || url.search || url.hash ||
          ['secure.chase.com', 'chaseoffers.chase.com', 'asset.chase.com', 'static.chasecdn.com', 'static2.chasecdn.com'].indexOf(url.hostname) < 0 ||
          !/^\/[A-Za-z0-9_./-]+\.js$/.test(url.pathname) || seen.indexOf(url.href) >= 0) continue;
      if (seen.length === 32) { limited = true; break; }
      seen.push(url.href);
      append('<meta data-milestone-public-script-src="' + escape(url.href) + '">');
    }
    append('<meta data-milestone-public-script-count="' + seen.length + '" data-milestone-public-script-limited="' + limited + '">');
  }
  // Diagnostic equality only. Neither value is added to the capture or grants source/action admission.
  function bindingComparison() {
    var page = new URL(location.href);
    if (page.origin !== 'https://secure.chase.com' || page.pathname !== '/web/auth/dashboard') return '';
    var accounts = [], conflictingField = false, malformed = false;
    [page.search.slice(1), page.hash.slice(1)].forEach(function (section) {
      section.split(/[?&;]/).forEach(function (part) {
        var separator = part.indexOf('=');
        if (separator < 0) return;
        try {
          var name = decodeURIComponent(part.slice(0, separator).replace(/\+/g, ' ')).toLowerCase();
          if (/^(accountidentifier|selectedaccountid|cardid|cardidentifier)$/.test(name)) conflictingField = true;
          if (name !== 'accountid') return;
          var value = decodeURIComponent(part.slice(separator + 1).replace(/\+/g, ' '));
          if (!validControl(value)) { malformed = true; return; }
          if (accounts.indexOf(value) < 0) accounts.push(value);
        } catch (_) { malformed = true; }
      });
    });
    var result = 'unknown';
    if (conflictingField || accounts.length > 1 || selectedControls.length > 1) result = 'conflict';
    else if (!malformed && accounts.length === 1 && selectedControls.length === 1 && validControl(selectedControls[0])) {
      result = accounts[0] === selectedControls[0] ? 'match' : 'different';
    }
    return ' data-milestone-benefits-selected-control-count="' + Math.min(selectedControls.length, 21) + '"' +
      ' data-milestone-benefits-route-control-comparison="' + result + '"';
  }
  function validControl(value) {
    return /^[A-Za-z0-9_:.\-]{6,256}$/.test(value) && !/(?:\d[_.:\-]*){12}\d/.test(value) &&
      !/^mds-select-.*-option-[0-9]+$/i.test(value);
  }
  try {
    visit(document.documentElement, 0, false);
    return chunks.join('').replace('<html', '<html' + bindingComparison());
  } catch (_) {
    // Never return a partial snapshot or include page data in an error.
    return null;
  }
})();
