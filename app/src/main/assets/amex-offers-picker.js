(() => {
    const configuredOrigin = 'https://global.americanexpress.com';
    const allowedRoutes = new Set(['/offers', '/offers/eligible', '/offers/enrolled']);
    const testId = name => '[data-testid="simple_switcher_' + name + '"]';
    const onOffers = () => window === window.top && location.origin === configuredOrigin &&
        allowedRoutes.has(location.pathname.replace(/\/$/, ''));
    const visible = node => node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible' &&
        !node.closest('[hidden], [inert], [aria-hidden="true"]');
    const matches = (root, selector) => [...root.querySelectorAll(selector)].filter(visible);

    function oneDisplay(root, name) {
        const elements = [...root.querySelectorAll(testId(name))];
        return elements.length === 1 ? elements[0].textContent.trim() : null;
    }

    function identity(node) {
        const product = oneDisplay(node, 'display_name');
        const rawEnding = oneDisplay(node, 'display_number_val');
        const ending = rawEnding ? rawEnding.replace(/\D/g, '') : null;
        const label = node.getAttribute('aria-label')?.trim();
        if (!product || product.length > 160 || !ending || !/^\d{4,5}$/.test(ending) ||
            !label || label.length > 300) return null;
        return { product, ending, label };
    }

    function selected() {
        if (!onOffers()) return null;
        const nodes = matches(document, testId('selected_option_display'));
        return nodes.length === 1 ? identity(nodes[0]) : null;
    }

    function openPicker(expectedLabel) {
        if (selected()?.label !== expectedLabel) return false;
        const controls = matches(document, testId('combobox') + '[role="combobox"]');
        if (controls.length !== 1 || controls[0].getAttribute('aria-expanded') !== 'false') return false;
        controls[0].click();
        return true;
    }

    function optionRows() {
        if (!onOffers()) return null;
        const lists = matches(document, testId('listbox') + '[role="listbox"]');
        if (lists.length !== 1) return null;
        const groups = matches(lists[0], testId('list_options_product_group'));
        if (!groups.length) return null;
        const entries = groups.flatMap(group => matches(group, '[role="option"]'))
            .filter(option => option.querySelector(testId('display_number_val')) !== null);
        if (!entries.length || entries.length > 100) return null;
        const rows = [];
        const identities = new Set();
        const labels = new Set();
        for (const option of entries) {
            const card = identity(option);
            const key = card && JSON.stringify([card.product, card.ending]);
            if (!card || identities.has(key) || labels.has(card.label) ||
                !['true', 'false'].includes(option.getAttribute('aria-selected'))) return null;
            identities.add(key);
            labels.add(card.label);
            rows.push({ card, option });
        }
        if (rows.filter(({ option }) => option.getAttribute('aria-selected') === 'true').length > 1) return null;
        return rows;
    }

    function changeCard(expectedBefore, expectedCard) {
        if (!expectedCard || selected()?.label !== expectedBefore) return false;
        const row = optionRows()?.find(({ card }) => card.label === expectedCard.label &&
            card.product === expectedCard.product && card.ending === expectedCard.ending);
        if (!row || row.option.getAttribute('aria-disabled') === 'true') return false;
        row.option.click();
        return true;
    }

    return { selected, openPicker, readOptions: () => optionRows()?.map(row => row.card) ?? null, changeCard };
})()
