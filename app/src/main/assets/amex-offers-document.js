/* Inspect visible merchant controls only within the expected card and Offers route. */
(() => {
    const cardSelector = '[data-testid="simple_switcher_selected_option_display"]';
    const addSelector = 'button[data-testid="merchantOfferListAddButton"]';
    const own = (object, key) => object && Object.getOwnPropertyDescriptor(object, key)?.value;
    const idOf = (value) => typeof value === 'string' && value.length > 0 && value.length <= 160
        ? value : Number.isSafeInteger(value) ? String(value) : null;

    function visible(element) {
        return element.getClientRects().length > 0 && getComputedStyle(element).visibility === 'visible' &&
            !element.closest('[hidden], [inert], [aria-hidden="true"]');
    }

    function rendererBinding(button) {
        const hostKeys = Object.getOwnPropertyNames(button).filter(
            (key) => /^__react(?:Fiber|InternalInstance)\$/.test(key));
        if (hostKeys.length !== 1) return null;
        let id;
        let list;
        let listDepth = -1;
        let total;
        let hasNextPage = false;
        let fiber = own(button, hostKeys[0]);
        const keys = [];
        let propId = null;
        for (let depth = 0; fiber && depth <= 25; depth++, fiber = own(fiber, 'return')) {
            const key = idOf(own(fiber, 'key'));
            if (depth === 5) id = key;
            if (key) keys.push(key);
            const props = own(fiber, 'memoizedProps');
            if (!propId && props && typeof props === 'object') {
                propId = idOf(own(own(props, 'offer'), 'offerId')) || idOf(own(props, 'offerId'));
            }
            const candidate = own(props, 'offersList');
            if (Array.isArray(candidate) && candidate.length <= 1000 &&
                (depth === 7 || candidate.length > 0 && candidate.every(item => item && typeof item === 'object' && idOf(own(item, 'offerId'))))) {
                list = candidate;
                listDepth = depth;
                total = own(props, 'totalOffers');
                hasNextPage = own(props, 'hasMore') === true || own(props, 'hasNextPage') === true;
                break;
            }
        }
        if (!Array.isArray(list) || list.length > 1000) return null;
        if (!id || listDepth !== 7) {
            const ids = new Set(list.map(row => idOf(own(row, 'offerId'))).filter(Boolean));
            if (!id || !ids.has(id)) {
                id = propId && ids.has(propId) ? propId : keys.find(candidate => ids.has(candidate)) || id;
            }
        }
        if (!id) return null;
        const countedAll = !hasNextPage && Number.isSafeInteger(total) && total === list.length;
        const partial = hasNextPage || total != null && !countedAll;
        return { id, list, countedAll, partial };
    }

    function displayText(value, limit) {
        if (typeof value !== 'string' || value.length > limit || /<\/?[a-z][^>]*>/i.test(value)) return null;
        return value.trim() || null;
    }

    // Amex keeps an offer's terms in terms.details (owner's log, 2026-12-18), as text or a list; markup becomes plain text.
    function plainText(value, limit) {
        const parts = [];
        const add = (item, depth) => {
            if (depth > 3 || parts.length >= 200) return;
            if (typeof item === 'string') parts.push(item);
            else if (Array.isArray(item)) item.slice(0, 200).forEach(entry => add(entry, depth + 1));
            else if (item && typeof item === 'object') {
                for (const key of ['text', 'description', 'value', 'content']) add(own(item, key), depth + 1);
            }
        };
        add(value, 0);
        const text = parts.map(part => part
            .replace(/<(?:br|\/p|\/li|\/div|\/h[1-6])\b[^>]*>/gi, '\n').replace(/<[^>]*>/g, '')
            .replace(/&nbsp;/g, ' ').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&lt;/g, '<')
            .replace(/&gt;/g, '>').replace(/&amp;/g, '&')).join('\n').trim();
        return text && text.length <= limit ? text : null;
    }

    function displayFields(row) {
        const terms = own(row, 'terms');
        return {
            merchant: displayText(own(row, 'merchantName'), 256),
            description: displayText(own(row, 'description'), 8192) || displayText(own(row, 'shortDescription'), 8192),
            terms: displayText(terms, 16384) || displayText(own(terms, 'text'), 16384) ||
                displayText(own(terms, 'description'), 16384) || plainText(own(terms, 'details'), 16384),
        };
    }

    // Names only, never values: where an offer row keeps its terms when none of the known fields has them.
    function fieldNames(list) {
        const name = /^[a-z][A-Za-z]{0,39}$/;
        const names = new Set();
        for (const row of list.slice(0, 20)) {
            if (!row || typeof row !== 'object') continue;
            for (const key of Object.getOwnPropertyNames(row)) {
                if (!name.test(key)) continue;
                names.add(key);
                const value = own(row, key);
                if (value && typeof value === 'object' && !Array.isArray(value)) {
                    for (const inner of Object.getOwnPropertyNames(value)) if (name.test(inner)) names.add(key + '.' + inner);
                }
            }
        }
        return [...names].sort().slice(0, 120);
    }

    function matchesCard(expectedCardLabel, route) {
        const path = location.pathname.replace(/\/$/, '');
        const routeMatches = route === '/offers' ? (path === '/offers' || path === '/offers/eligible') : path === route;
        if (window !== window.top || !routeMatches || location.origin !== 'https://global.americanexpress.com' || !expectedCardLabel) return null;
        const cards = [...document.querySelectorAll(cardSelector)].filter(visible);
        return cards.length === 1 && cards[0].getAttribute('aria-label') === expectedCardLabel;
    }

    const availableEmptyPattern = /(?:^no (?:new |available )?offers (?:available|at this time|right now)(?: for this card)?[.!]?$|\b(?:no (?:new |available )?offers(?: available)?|don't have any (?:new |available )?offers|have no (?:new |available )?offers|added all (?:of )?your (?:available )?offers|check back (?:soon|later) for (?:new |more )?offers|all offers (?:have been )?added)\b)/i;

    function showsEmptyList(scope, message) {
        if (!scope || scope.matches('[aria-busy="true"]') ||
            [...scope.querySelectorAll('[aria-busy="true"], [role="progressbar"]')].some(visible)) return false;
        return [...scope.querySelectorAll('[role="status"], p, h1, h2, h3, h4, [data-testid*="empty" i], [data-testid*="noOffer" i]')].some(node => {
            if (!visible(node)) return false;
            const text = node.textContent.trim().replace(/\s+/g, ' ');
            return text.length > 0 && text.length <= 240 && message.test(text);
        });
    }

    function findEmptyAvailableModel() {
        const main = [...document.querySelectorAll('main, [role="main"]')].filter(visible);
        const scope = main.length === 1 ? main[0] : document.body;
        if (!scope || isBusy(scope)) return null;
        // 1. Check whether Amex's offersList is already populated with only CARD promos or ENROLLED rows.
        const probes = [...scope.querySelectorAll('[data-testid]')].filter(el => {
            const id = el.getAttribute('data-testid') || '';
            return !id.startsWith('simple_switcher_') && visible(el);
        }).slice(0, 150);
        for (const el of probes) {
            const hostKeys = Object.getOwnPropertyNames(el).filter(k => /^__react(?:Fiber|InternalInstance)\$/.test(k));
            if (hostKeys.length !== 1) continue;
            let fiber = own(el, hostKeys[0]);
            for (let depth = 0; fiber && depth <= 25; depth++, fiber = own(fiber, 'return')) {
                const props = own(fiber, 'memoizedProps');
                const list = own(props, 'offersList');
                if (!Array.isArray(list) || list.length > 1000) continue;
                const total = own(props, 'totalOffers');
                const hasNextPage = own(props, 'hasMore') === true || own(props, 'hasNextPage') === true;
                const countedAll = !hasNextPage && Number.isSafeInteger(total) && total === list.length;
                const partial = hasNextPage || total != null && !countedAll;
                if (partial) continue;
                if (list.length === 0) {
                    if (countedAll) return { rows: [], merchantAvailable: 0, cardOfferCount: 0, complete: true, countedAll: true, byId: new Map(), list };
                    continue;
                }
                let cardOfferCount = 0;
                let known = true;
                const seen = new Set();
                for (const row of list) {
                    const id = idOf(own(row, 'offerId'));
                    if (!id || seen.has(id)) { known = false; break; }
                    seen.add(id);
                    const type = own(row, 'offerType');
                    if (type === 'CARD') { cardOfferCount++; continue; }
                    const status = own(own(row, 'enrollmentDetails'), 'status');
                    if (type !== 'MERCHANT' || (status !== 'ENROLLED' && status !== 'enrolled')) {
                        known = false;
                        break;
                    }
                }
                if (known) {
                    return { rows: [], merchantAvailable: 0, cardOfferCount, complete: true, countedAll, byId: new Map(), list };
                }
            }
        }
        // 2. Otherwise accept an explicit empty-state message inside a non-busy page.
        if (showsEmptyList(scope, availableEmptyPattern)) {
            return { rows: [], merchantAvailable: 0, cardOfferCount: 0, complete: true, countedAll: true, byId: new Map(), list: null };
        }
        return null;
    }

    function inspect(expectedCardLabel) {
        if (!matchesCard(expectedCardLabel, '/offers')) return null;
        if ([...document.querySelectorAll('[role="dialog"], dialog[open]')].some(visible)) return null;
        const buttons = [...document.querySelectorAll(addSelector)].filter(visible);
        if (!buttons.length) {
            const empty = findEmptyAvailableModel();
            if (!empty) return null;
            const { list, ...model } = empty;
            return model;
        }
        if (buttons.length > 500) return null;
        const first = rendererBinding(buttons[0]);
        if (!first) return null;

        const modelIds = new Set();
        const available = new Map();
        let cardOfferCount = 0;
        let knownTypesAndStatuses = true;
        for (const row of first.list) {
            const id = idOf(own(row, 'offerId'));
            if (!id || modelIds.has(id)) return null;
            modelIds.add(id);
            const type = own(row, 'offerType');
            if (type === 'CARD') {
                cardOfferCount++;
                continue;
            }
            const status = own(own(row, 'enrollmentDetails'), 'status');
            if (type !== 'MERCHANT') knownTypesAndStatuses = false;
            else if (status === 'NOT_ENROLLED' || status === 'not_enrolled') {
                const title = own(row, 'title');
                const expiry = own(own(row, 'expiration'), 'text');
                if (typeof title !== 'string' || !title.trim() || title.length > 500) knownTypesAndStatuses = false;
                available.set(id, { id, ...displayFields(row), title: typeof title === 'string' ? title.slice(0, 500) : '',
                    expiration: typeof expiry === 'string' && expiry.length <= 200 ? expiry : null });
            }
            else if (status !== 'ENROLLED' && status !== 'enrolled') knownTypesAndStatuses = false;
        }
        const byId = new Map();
        for (const button of buttons) {
            const match = rendererBinding(button);
            if (!match || match.list !== first.list || !available.has(match.id) || byId.has(match.id)) return null;
            byId.set(match.id, button);
        }
        return {
            rows: [...byId.keys()].map(id => available.get(id)),
            merchantAvailable: available.size,
            cardOfferCount,
            countedAll: first.countedAll,
            complete: !first.partial && knownTypesAndStatuses && byId.size === available.size,
            byId,
        };
    }

    function readAvailable(label) {
        const model = inspect(label);
        if (!model) return null;
        const { byId, ...counts } = model;
        return { ...counts, visibleIds: [...byId.keys()] };
    }

    function dispatch(label, approvedOfferId, expectedTitle, expectedExpiry) {
        const model = inspect(label);
        if (!model?.complete) return false;
        const row = model.rows.find(item => item.id === approvedOfferId);
        if (!row || row.title !== expectedTitle || row.expiration !== expectedExpiry) return false;
        const button = model.byId.get(approvedOfferId);
        if (!button || button.matches(':disabled, [aria-disabled="true"]')) return false;
        button.click();
        return true;
    }

    // The caller is responsible for campaign eligibility and a fresh post-click enrollment check.
    function readAdded(label) {
        if (!matchesCard(label, '/offers/enrolled')) return null;
        const scopes = [...document.querySelectorAll('[data-testid="addedToCardViewAllContainer"]')].filter(visible);
        if (scopes.length !== 1) return null;
        const scope = scopes[0];
        const detailsSelector = 'button[data-testid="merchantOfferDetailsLink"]';
        const successSelector = '[data-testid="merchantOfferSuccessIcon"]';
        const details = [...scope.querySelectorAll(detailsSelector)].filter(visible);
        const successes = [...scope.querySelectorAll(successSelector)].filter(visible);
        if (!details.length && !successes.length && showsEmptyList(scope,
            /^(?:no offers added(?: to (?:this |your )?card)?|you (?:have not|haven't) added any offers(?: to (?:this |your )?card)?(?: yet)?)[.!]?$/i)) return { rows: [], countedAll: true };
        if (!details.length || details.length > 500 || details.length !== successes.length) return null;
        const first = rendererBinding(details[0]);
        if (!first) return null;

        const rows = new Map();
        for (const row of first.list) {
            const id = idOf(own(row, 'offerId'));
            const type = own(row, 'offerType');
            if (type === 'CARD') continue;
            const status = own(own(row, 'enrollmentDetails'), 'status');
            const title = own(row, 'title');
            const expiration = own(own(row, 'expiration'), 'text');
            if (!id || rows.has(id) || type !== 'MERCHANT' ||
                typeof status !== 'string' || !/^(enrolled|added)$/i.test(status) ||
                typeof title !== 'string' || !title.trim() || title.length > 500) return null;
            rows.set(id, { id, title, ...displayFields(row), expiration: typeof expiration === 'string' && expiration.length <= 200 ? expiration : null });
        }
        if (rows.size !== details.length) return null;

        const seenIds = new Set();
        const seenSuccess = new Set();
        for (const button of details) {
            const match = rendererBinding(button);
            if (!match || match.list !== first.list || !rows.has(match.id) || seenIds.has(match.id)) return null;
            seenIds.add(match.id);
            let marker = null;
            for (let parent = button.parentElement; parent && parent !== scope; parent = parent.parentElement) {
                if (parent.querySelectorAll(detailsSelector).length !== 1) break;
                const markers = [...parent.querySelectorAll(successSelector)].filter(visible);
                if (markers.length === 1) {
                    marker = markers[0];
                    break;
                }
                if (markers.length > 1) break;
            }
            if (!marker || seenSuccess.has(marker)) return null;
            seenSuccess.add(marker);
        }
        const read = [...rows.values()];
        return { rows: read, countedAll: first.countedAll, partial: first.partial,
            fields: read.length && !read.some(row => row.terms) ? fieldNames(first.list) : [] };
    }

    const prevSymbol = Symbol.for('ms.amex.switchPrev');

    function currentBinding(route) {
        if (route === '/offers/enrolled') {
            const scopes = [...document.querySelectorAll('[data-testid="addedToCardViewAllContainer"]')].filter(visible);
            if (scopes.length !== 1) return { list: null, btn: null, empty: false, busy: isBusy(document.body) };
            const scope = scopes[0];
            const details = [...scope.querySelectorAll('button[data-testid="merchantOfferDetailsLink"]')].filter(visible);
            const first = details.length ? rendererBinding(details[0]) : null;
            return { list: first?.list || null, btn: details[0] || null, empty: !details.length, busy: isBusy(scope) };
        }
        const buttons = [...document.querySelectorAll(addSelector)].filter(visible);
        const first = buttons.length ? rendererBinding(buttons[0]) : null;
        const emptyModel = buttons.length ? null : findEmptyAvailableModel();
        const main = [...document.querySelectorAll('main, [role="main"]')].filter(visible)[0] || document.body;
        return { list: first?.list || emptyModel?.list || null, btn: buttons[0] || null, empty: !buttons.length, busy: isBusy(main) };
    }

    function isBusy(scope) {
        if (!scope) return false;
        return scope.matches('[aria-busy="true"]') ||
            [...scope.querySelectorAll('[aria-busy="true"], [role="progressbar"]')].some(visible);
    }

    function markBeforeSwitch(route) {
        globalThis[prevSymbol] = { ...currentBinding(route), emptyPolls: 0 };
        return true;
    }

    function switchState(expectedLabel, route) {
        if (!matchesCard(expectedLabel, route)) return 'waiting_card';
        const prev = globalThis[prevSymbol];
        const cur = currentBinding(route);
        if (cur.busy) return 'busy';
        if (!prev) return 'changed';
        if (cur.list && cur.list !== prev.list) return 'changed';
        if (cur.btn && cur.btn !== prev.btn) return 'changed';
        if (cur.empty && !prev.empty) return 'changed';
        if (cur.empty && prev.empty) {
            prev.emptyPolls = (prev.emptyPolls || 0) + 1;
            return prev.emptyPolls >= 12 ? 'changed' : 'busy';
        }
        return 'unchanged';
    }

    function actionState(expectedLabel, offerId) {
        if (!matchesCard(expectedLabel, '/offers')) return 'wrong_page';
        if ([...document.querySelectorAll('[role="dialog"], dialog[open]')].some(visible)) return 'dialog';
        const main = [...document.querySelectorAll('main, [role="main"]')].filter(visible)[0] || document.body;
        const buttons = [...document.querySelectorAll(addSelector)].filter(visible);
        let targetButton = null;
        for (const button of buttons) {
            const match = rendererBinding(button);
            if (match?.id === offerId) {
                targetButton = button;
                break;
            }
        }
        if (!targetButton) return isBusy(main) ? 'busy' : 'removed';
        if (targetButton.matches(':disabled, [aria-disabled="true"]') || isBusy(targetButton) || isBusy(main)) return 'busy';
        return 'pending';
    }

    return { readAvailable, readAdded, dispatch, markBeforeSwitch, switchState, actionState };
})();

