(function (nonce) {
    'use strict';
    // Read only. Never follows links, opens tiles, scrolls, or sends an enrollment request.
    var roots = [document], nodes = 0, grids = [], selected = [], limited = false;
    for (var i = 0; i < roots.length; i++) {
        var all = roots[i].querySelectorAll('*');
        nodes += all.length;
        if (nodes > 50000 || roots.length > 256) { limited = true; break; }
        for (var j = 0; j < all.length; j++) {
            var e = all[j];
            if (e.shadowRoot) roots.push(e.shadowRoot);
            if (e.matches('.offerTileGridSectionContainer')) grids.push(e);
            if (e.matches('[role="option"][aria-selected="true"]') && e.getClientRects().length) selected.push(e);
        }
    }
    if (limited || grids.length !== 1) return null;
    // Read only the selected card's image alt or its dedicated name slot, never general account text.
    var label = null;
    if (selected.length === 1) {
        var images = selected[0].querySelectorAll('img[alt]');
        var text = images.length === 1 ? images[0].getAttribute('alt') : '';
        if (!text.trim()) {
            var media = selected[0].querySelectorAll('[data-testid$="-media-asset"]');
            var name = media.length === 1 ? media[0].nextElementSibling : null;
            if (name) text = name.textContent;
        }
        text = text.replace(/\s+/g, ' ').trim();
        if (text.length <= 160 && /^[^\d$\u00a3\u20ac\x00-\x1f]{1,150}(?:\s*\([^\d$\u00a3\u20ac\x00-\x1f]*[0-9]{4,5}\))?$/.test(text)) label = text;
    }
    return JSON.stringify({ version: 1, nonce: nonce, page: 'offers', label: label });
})(__MILESTONE_NONCE__)
