# Scripts

From the repository root, use Python 3.11 or later.

- `python scripts/inspect_chase_offers.py CAPTURE.html`: inspect saved Chase offer structure and ephemeral DOM-ID equality counts without printing page text, URLs or identifiers. `--stdin` accepts a capture stream. This tool has no device/network access and does not prove issuer offer identity, eligibility or completeness.
- `python scripts/validate.py --help`: list the existing repository validation profiles.

The offer inspector has an 8 MiB input cap, a 512-level depth cap and a 100000-element cap. Empty or invalid input returns exit 2 with a fixed JSON error. Identifiers are compared only in memory within that document; no fingerprints or identifier values are printed. Tests: `python -m unittest discover -s scripts/tests -p test_inspect_chase_offers.py`.

For source qualification, the Python API `inspect_many(captures)` accepts an iterable of at most 32 saved HTML strings and reports only pairwise DOM-ID equality counts. It retains no page text or identifiers in its return value and does not establish same-card identity, offer state or cross-refresh stability. The `buttons` and `icons` counters name test-hook families, not verified control roles; both hooks are SVGs in the inspected Chase snapshot.

The details diagnostic reports only counts of offer-detail pages, scoped added-state markers and populated terms sections. It ignores markers outside a details page and content in templates, scripts and styles. These structural counts do not establish enrollment, eligibility, card/offer binding or complete coverage, and no terms text is returned.

The current-source diagnostic adds `source_identity` without changing raw DOM-ID counts. A `carousel_<rank>_<offerIdentifier>` decoration resolves only against one unique identity in one grid in the same document. Unmatched decorations, duplicate grid IDs and multiple grids remain unresolved; an actual exact ID match takes precedence. No identifier or fingerprint is returned.

`grid_position_evidence` counts the leading position/total fields in the current renderer's tile accessibility labels without returning their remaining text. Full reported position coverage requires one ordinary grid, no virtual grid, a consistent positive total, every position exactly once and no missing or malformed labels. This verifies only the rendered position range; it does not prove fresh issuer state, correct-card binding, eligibility or source admission. Virtual or partial views remain partial.
