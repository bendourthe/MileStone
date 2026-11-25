/* Native-only exact-target enqueue. The read function is the bounded read-only projection.
 * This is not an issuer confirmation and must never be installed by Capture/test flows. */
(function(request, read) {
  'use strict';
  if (window !== window.top || location.href !== request.url || !/^[0-9a-f]{32}$/.test(request.nonce) ||
      !/^r_[0-9a-f]{32}$/.test(request.requestId)) return false;
  const before = location.href, key = '__milestoneOffer_' + request.nonce;
  let packet;
  try { packet = JSON.parse(read()); } catch (_) { return false; }
  if (!packet || packet.nonce !== request.nonce || packet.limited || !packet.accountsComplete ||
      packet.accounts.length === 0 || packet.rows.length !== 1) return false;
  const row = packet.rows[0];
  const fields = ['terms', 'endDate', 'endTimestamp', 'state', 'add', 'check'];
  if (!request.expected || Object.keys(request.expected).sort().join(',') !== [...fields].sort().join(',') ||
      fields.some(field => row[field] !== request.expected[field])) return false;
  if (row.id !== request.offer || !['NEW', 'SERVED'].includes(row.state) || !row.add || row.check) return false;
  const tiles = Array.from(document.querySelectorAll('.offerTileGridSectionContainer [data-testid="commerce-tile"]'))
    .filter(tile => tile.getAttribute('id') === request.offer);
  if (tiles.length !== 1) return false;
  const tile = tiles[0], plus = tile.querySelectorAll('[data-testid="commerce-tile-button"]');
  if (plus.length !== 1 || tile.querySelectorAll('[data-testid="commerce-tile-icon"]').length) return false;
  for (let node = plus[0]; node; node = node.parentElement) {
    if (node.hidden || node.inert || node.getAttribute('aria-disabled') === 'true' || node.getAttribute('aria-hidden') === 'true') return false;
  }
  const visible = node => { const style = getComputedStyle(node), rect = node.getBoundingClientRect();
    return style.display !== 'none' && style.visibility === 'visible' && rect.width > 0 && rect.height > 0; };
  if (!visible(tile) || !visible(plus[0]) ||
      Array.from(document.querySelectorAll('[role="dialog"],dialog')).some(visible)) return false;
  const button = plus[0].closest('button');
  const control = button && tile.contains(button) ? button : tile;
  if (control.disabled || typeof control.click !== 'function' || location.href !== before) return false;
  if (request.phase === 'arm') {
    if (Object.prototype.hasOwnProperty.call(document, key)) return false;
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
