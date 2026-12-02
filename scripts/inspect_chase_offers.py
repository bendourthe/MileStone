"""Inspect saved Chase offer markup without emitting text, URLs or identifier values.

From the repository root with Python 3.11+: python scripts/inspect_chase_offers.py CAPTURE.html
Use --stdin for an existing private capture stream. Output is count-only JSON.
This offline diagnostic never executes the page, accesses a device, or proves source admission.
"""
from __future__ import annotations

import argparse
from collections import Counter
from collections.abc import Iterable
import hashlib
from html.parser import HTMLParser
import json
import re
from pathlib import Path
import secrets
import sys
from urllib.parse import urlsplit

MAX_BYTES = 8 * 1024 * 1024
MAX_DEPTH = 512
MAX_NODES = 100_000
MAX_CAPTURES = 32
VOID = frozenset("area base br col embed hr img input link meta param source track wbr".split())


class InvalidCapture(ValueError):
    """Fixed failure type; captured data must never become an error message."""


class _Inspector(HTMLParser):
    def __init__(self, salt: bytes | None = None):
        super().__init__(convert_charrefs=True)
        self.stack: list[tuple[str, str, bool]] = []
        self.sections = {name: {"tiles": 0, "buttons": 0, "icons": 0} for name in ("grid", "carousel", "other")}
        self.links: Counter[str] = Counter()
        self.ids: Counter[bytes] = Counter()
        self.section_ids: dict[str, set[bytes]] = {name: set() for name in self.sections}
        self.grid_positions: Counter[int] = Counter()
        self.grid_totals: Counter[int] = Counter()
        self.invalid_grid_positions = 0
        self.ordinary_grids = self.virtual_grids = 0
        self.grid_containers = 0
        self.grid_ids: Counter[bytes] = Counter()
        self.carousel_ids: list[tuple[bytes, bytes | None]] = []
        self.missing = self.redacted = self.nodes = 0
        self.tile: tuple[int, str] | None = None
        self.salt = salt if salt is not None else secrets.token_bytes(32)
        self.details = {"pages": 0, "added_markers": 0, "terms_sections": 0, "nonempty_terms_sections": 0}
        self.detail_roots: list[int] = []
        self.term_roots: list[tuple[int, int]] = []
        self.populated_terms: set[int] = set()

    def handle_starttag(self, tag, attrs):
        self.nodes += 1
        if self.nodes > MAX_NODES or len(self.stack) >= MAX_DEPTH:
            raise InvalidCapture()
        a = dict(attrs)
        inactive = tag in ("template", "script", "style", "noscript") or bool(self.stack and self.stack[-1][2])
        classes = a.get("class", "").split()
        if not inactive:
            if "offerDetailPageContainer" in classes and tag not in VOID:
                self.details["pages"] += 1
                self.detail_roots.append(len(self.stack))
            if self.detail_roots:
                if a.get("data-testid") == "added-to-card-alert":
                    self.details["added_markers"] += 1
                if "offerDetailsTermsContent" in classes and tag not in VOID:
                    self.details["terms_sections"] += 1
                    self.term_roots.append((len(self.stack), self.details["terms_sections"]))
        if not inactive:
            self.ordinary_grids += int("carouselExploreMoreGridContainer" in classes)
            self.virtual_grids += int("carouselExploreMoreVirtualGridContainer" in classes)
        section = self.stack[-1][1] if self.stack else "other"
        if "offerTileGridSectionContainer" in classes:
            self.grid_containers += int(not inactive)
            section = "grid"
        elif "carouselOfferTileContainer" in classes:
            section = "carousel"
        if not inactive and a.get("data-testid") == "commerce-tile":
            if self.tile is not None or len(a) != len(attrs):
                raise InvalidCapture()
            self.tile = (len(self.stack), section)
            self.sections[section]["tiles"] += 1
            if section == "grid":
                position = re.match(r"^([0-9]{1,6}) of ([0-9]{1,6})(?:\s|$)", a.get("aria-label", ""))
                if position and 1 <= int(position[1]) <= int(position[2]) <= MAX_NODES:
                    self.grid_positions[int(position[1])] += 1
                    self.grid_totals[int(position[2])] += 1
                else:
                    self.invalid_grid_positions += 1
            identity = a.get("id") or ""
            if not identity:
                self.missing += 1
            elif "#" in identity:
                self.redacted += 1
            else:
                fingerprint = hashlib.sha256(self.salt + identity.encode("utf-8")).digest()
                self.ids[fingerprint] += 1
                self.section_ids[section].add(fingerprint)
                if section == "grid":
                    self.grid_ids[fingerprint] += 1
                elif section == "carousel":
                    # The observed renderer may decorate an offerIdentifier with its carousel rank.
                    # Keep an unmatched decoration opaque; only a unique same-capture grid match resolves it.
                    match = re.fullmatch(r"carousel_[0-9]{1,8}_(.+)", identity)
                    candidate = hashlib.sha256(self.salt + match.group(1).encode("utf-8")).digest() if match else None
                    self.carousel_ids.append((fingerprint, candidate))
            href = (a.get("href") or "").strip()
            try:
                scheme = urlsplit(href).scheme.lower()
            except ValueError:
                scheme = "invalid"
            kind = "empty" if not href else "fragment" if href.startswith("#") else scheme if scheme in ("https", "javascript") else "relative" if not scheme else "other"
            self.links[kind] += 1
        if not inactive and self.tile is not None:
            counts = self.sections[self.tile[1]]
            if a.get("data-testid") == "commerce-tile-button":
                counts["buttons"] += 1
            if a.get("data-testid") == "commerce-tile-icon":
                counts["icons"] += 1
        if tag not in VOID:
            self.stack.append((tag, section, inactive))

    def handle_startendtag(self, tag, attrs):
        self.handle_starttag(tag, attrs)
        if tag not in VOID:
            self.handle_endtag(tag)

    def handle_endtag(self, tag):
        index = next((i for i in range(len(self.stack) - 1, -1, -1) if self.stack[i][0] == tag), None)
        if index is None:
            return
        if self.tile is not None and index <= self.tile[0]:
            if index < self.tile[0]:
                raise InvalidCapture()
            self.tile = None
        self.detail_roots = [depth for depth in self.detail_roots if depth < index]
        self.term_roots = [(depth, number) for depth, number in self.term_roots if depth < index]
        self.stack = self.stack[:index]

    def handle_data(self, data):
        if self.term_roots and self.stack and not self.stack[-1][2] and data.strip():
            self.populated_terms.update(number for _, number in self.term_roots)

    def source_identity(self):
        canonical = set()
        matched = set()
        resolved = unresolved = 0
        for raw, candidate in self.carousel_ids:
            if raw in self.grid_ids:
                canonical.add(raw)
                if self.grid_containers == 1 and self.grid_ids[raw] == 1:
                    matched.add(raw)
            elif self.grid_containers == 1 and candidate is not None and self.grid_ids[candidate] == 1:
                canonical.add(candidate)
                matched.add(candidate)
                resolved += 1
            else:
                canonical.add(raw)
                unresolved += int(candidate is not None)
        return {
            "grid_container_count": self.grid_containers,
            "grid_offer_id_groups": len(self.grid_ids),
            "grid_id_conflicts": sum(count > 1 for count in self.grid_ids.values()),
            "carousel_grid_id_matches": len(matched),
            "resolved_prefixed_carousel_tiles": resolved,
            "unresolved_prefixed_carousel_tiles": unresolved,
            "grid_carousel_offer_groups": len(set(self.grid_ids) | canonical),
        }

    def grid_position_evidence(self):
        total = next(iter(self.grid_totals)) if len(self.grid_totals) == 1 else None
        covers_total = bool(
            total and self.grid_containers == 1 and self.ordinary_grids == 1 and self.virtual_grids == 0
            and self.invalid_grid_positions == 0 and self.sections["grid"]["tiles"] == total
            and len(self.grid_positions) == total and all(count == 1 for count in self.grid_positions.values())
        )
        return {
            "ordinary_grid_containers": self.ordinary_grids,
            "virtual_grid_containers": self.virtual_grids,
            "reported_total": total,
            "distinct_reported_totals": len(self.grid_totals),
            "distinct_positions": len(self.grid_positions),
            "duplicate_positions": sum(count - 1 for count in self.grid_positions.values()),
            "missing_or_invalid_positions": self.invalid_grid_positions,
            "positions_cover_reported_total": covers_total,
        }

    def result(self):
        if self.tile is not None:
            raise InvalidCapture()
        return {
            "details": {**self.details, "nonempty_terms_sections": len(self.populated_terms)},
            "sections": self.sections,
            "links": dict(sorted(self.links.items())),
            "identity": {
                "missing_dom_ids": self.missing,
                "redacted_dom_ids": self.redacted,
                "distinct_dom_id_groups": len(self.ids),
                "repeated_dom_id_groups": sum(n > 1 for n in self.ids.values()),
                "cross_section_dom_id_matches": len(self.section_ids["grid"] & self.section_ids["carousel"]),
            },
            "source_identity": self.source_identity(),
            "grid_position_evidence": self.grid_position_evidence(),
            "source_admission": "not_established",
        }


def _parse(html: str, salt: bytes | None = None) -> _Inspector:
    if not html.strip() or len(html.encode("utf-8")) > MAX_BYTES:
        raise InvalidCapture()
    parser = _Inspector(salt)
    parser.feed(html)
    parser.close()
    return parser


def inspect(html: str) -> dict:
    return _parse(html).result()


def inspect_many(captures: Iterable[str]) -> dict:
    """Compare saved documents with one ephemeral key; export counts only."""
    salt = secrets.token_bytes(32)
    reports = []
    groups = []
    for html in captures:
        if len(reports) >= MAX_CAPTURES:
            raise InvalidCapture()
        parsed = _parse(html, salt)
        reports.append(parsed.result())
        groups.append(set(parsed.ids))
    if not reports:
        raise InvalidCapture()
    return {
        "captures": reports,
        "comparisons": [
            {"left": left, "right": right, "dom_id_matches": len(groups[left] & groups[right])}
            for left in range(len(groups)) for right in range(left + 1, len(groups))
        ],
        "source_admission": "not_established",
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", nargs="?", type=Path)
    parser.add_argument("--stdin", action="store_true", help="Read an existing capture stream; never print its content")
    args = parser.parse_args(argv)
    if bool(args.capture) == args.stdin:
        parser.error("Provide one saved capture path or --stdin")
    try:
        if args.stdin:
            data = sys.stdin.buffer.read(MAX_BYTES + 1)
        else:
            with args.capture.open("rb") as handle:
                data = handle.read(MAX_BYTES + 1)
    except OSError:
        print(json.dumps({"error": "unreadable_capture"}))
        return 2
    try:
        if len(data) > MAX_BYTES:
            raise InvalidCapture()
        result = inspect(data.decode("utf-8"))
    except (InvalidCapture, UnicodeError):
        print(json.dumps({"error": "invalid_capture"}))
        return 2
    print(json.dumps(result, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
