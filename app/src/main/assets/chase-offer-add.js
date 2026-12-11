/* Native-only exact-target enqueue. The read function is the bounded read-only projection.
 * This is not an issuer confirmation and must never be installed by Capture/test flows. */
(function(request, read) {
  'use strict';
  const reject = reason => request.diagnostics === true && request.phase === 'arm' ? reason : false;
  if (window !== window.top || location.href !== request.url || !/^[0-9a-f]{32}$/.test(request.nonce) ||
      !/^r_[0-9a-f]{32}$/.test(request.requestId)) return reject('REQUEST');
  const before = location.href, key = '__milestoneOffer_' + request.nonce;
  let packet;
  try { packet = JSON.parse(read()); } catch (_) { return reject('READ'); }
  if (!packet || packet.nonce !== request.nonce) return reject('PACKET');
  if (packet.limited) {
    const flags = Number.isInteger(packet.limitFlags) ? packet.limitFlags : 0;
    const labels = {1: 'PACKET_LIMIT_GRID_FIBER', 2: 'PACKET_LIMIT_CAROUSEL_FIBER',
      4: 'PACKET_LIMIT_CHILD_DEPTH', 8: 'PACKET_LIMIT_CHILD_NODES', 16: 'PACKET_LIMIT_CHILD_ARRAY'};
    return reject(labels[flags] || (flags > 0 && flags <= 31 ? 'PACKET_LIMIT_MULTIPLE_' + [1, 2, 4, 8, 16].map(bit => flags & bit ? '1' : '0').join('') : 'PACKET_LIMIT'));
  }
  if (!packet.accountsComplete || packet.accounts.length === 0) return reject('PACKET_ACCOUNTS');
  if (packet.rows.length !== 1) return reject('PACKET_ROWS');
  const row = packet.rows[0];
  const fields = ['description', 'terms', 'endDate', 'endTimestamp', 'state', 'add', 'check'];
  if (!request.expected || Object.keys(request.expected).sort().join(',') !== [...fields].sort().join(',') ||
      fields.some(field => row[field] !== request.expected[field])) return reject('WITNESS');
  if (row.id !== request.offer || !['NEW', 'SERVED'].includes(row.state) || !row.add || row.check) return reject('STATE');
  const tiles = Array.from(document.querySelectorAll('.offerTileGridSectionContainer [data-testid="commerce-tile"]'))
    .filter(tile => tile.getAttribute('id') === request.offer);
  if (tiles.length > 1) return reject('TILE');
  let tile = tiles[0];
  if (!tile || !tile.querySelector('[data-testid="commerce-tile-button"], [data-testid="commerce-tile-icon"]')) {
    const featured = Array.from(document.querySelectorAll('.carouselOfferTileContainer [data-testid="commerce-tile"]'))
      .filter(candidate => {
        if (candidate.closest('.offerTileGridSectionContainer')) return false;
        const id = candidate.getAttribute('id');
        return id && (id === request.offer || id.replace(/^carousel_[0-9]{1,8}_/, '') === request.offer);
      });
    if (featured.length !== 1) return reject('TILE');
    tile = featured[0];
  }
  const plus = tile.querySelectorAll('[data-testid="commerce-tile-button"]');
  if (plus.length !== 1 || tile.querySelectorAll('[data-testid="commerce-tile-icon"]').length) return reject('CONTROL');
  const button = plus[0].closest('button');
  const control = button && tile.contains(button) ? button : tile;
  // The issuer hides its decorative SVG from accessibility, not the tile button.
  for (let node = plus[0]; node; node = node.parentElement) {
    const decoration = node === plus[0] && node !== control && node.localName === 'svg';
    if (node.hidden || node.inert || node.getAttribute('aria-disabled') === 'true' ||
        node.getAttribute('aria-hidden') === 'true' && !decoration) return reject('ANCESTOR');
  }
  const visible = node => { const style = getComputedStyle(node), rect = node.getBoundingClientRect();
    return style.display !== 'none' && style.visibility === 'visible' && rect.width > 0 && rect.height > 0; };
  if (!visible(tile) || !visible(plus[0])) return reject('GEOMETRY');
  if (Array.from(document.querySelectorAll('[role="dialog"],dialog')).some(visible)) return reject('MODAL');
  if (control.disabled || typeof control.click !== 'function' || location.href !== before) return reject('DISABLED');
  if (request.phase === 'arm') {
    if (Object.prototype.hasOwnProperty.call(document, key)) return reject('REPLAY');
    Object.defineProperty(document, key, {value: {tile, control, requestId: request.requestId, used: false}});
    return true;
  }
  const witness = Object.getOwnPropertyDescriptor(document, key)?.value;
  if (request.phase !== 'dispatch' || !witness || witness.used || witness.requestId !== request.requestId ||
      witness.tile !== tile || witness.control !== control || !tile.isConnected || location.href !== before) return false;
  witness.used = true;
  control.click();
  return true;
})(__MILESTONE_OFFER_ACTION__, __MILESTONE_OFFER_READ__);
