"""Maintain the bundled card library (ADR-0011): validate, reconcile coverage, merge reviewed changes, snapshot sources.

Standard library only. Nothing here runs in the app or touches wallet data; it is an authoring tool. Fetching reads
public issuer pages from reviewed HTTPS sources only, never follows embedded instructions, and never forwards cookies
or authorization headers.

Commands (run from the repository root):
  validate BUNDLE                                    check a catalog with the app loader's rules
  coverage BUNDLE INVENTORY [--markdown OUT]         reconcile frozen issuer inventories with the catalog
  merge BUNDLE CANDIDATE --out OUT --date YYYY-MM-DD apply reviewed additions and corrections as a new revision
  fetch SOURCES --snapshot OUT [--previous PREV]     snapshot reviewed source pages and list changed ones
  from-research RESEARCH... --bundle BUNDLE --candidate OUT --inventory OUT
                                                     turn dated research files into one candidate and inventory
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import http.client
import ipaddress
import json
import os
import re
import socket
import ssl
import sys
import urllib.parse
from decimal import Decimal
from pathlib import Path
from typing import Callable

SCHEMA = 1
ID = re.compile(r"^[a-z0-9]+(?:[.-][a-z0-9]+)*$")
COUNTRY = re.compile(r"^[A-Z]{2}$")
CURRENCY = re.compile(r"^[A-Z]{3}$")
DECIMAL = re.compile(r"^\d{1,18}(?:\.\d{1,6})?$")
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
MAX_LABEL = 256
MAX_TERMS = 4096
MAX_RATE = Decimal(1000)
MAX_AMOUNT = Decimal(1_000_000_000)
MAX_CATALOG_CHARS = 8 * 1024 * 1024

SEGMENTS = {"PERSONAL", "BUSINESS"}
STATUSES = {"CURRENT", "LEGACY"}
COVERAGE = {"REVIEWED", "PARTIAL", "UNKNOWN"}
UNITS = {"POINTS", "MILES", "CASH"}
CHANNELS = {"ANY", "ONLINE", "IN_PERSON", "ISSUER_TRAVEL_PORTAL"}
PERIODS = {"MONTH", "QUARTER", "CALENDAR_YEAR", "CARDMEMBER_YEAR"}

# Allowed keys per record; anything else is rejected, exactly as the app loader rejects unknown fields.
KEYS = {
    "catalog": ({"schema", "revision", "publishedOn", "institutions", "programs", "categories", "products"}, set()),
    "institution": ({"id", "name", "country"}, {"legalIssuer", "brandOf", "aliases", "connectorProgramId"}),
    "program": ({"id", "name", "unit"}, {"currency", "institutionId", "connectorProgramId"}),
    "category": ({"id", "name"}, set()),
    "product": ({"id", "institutionId", "country", "name", "segment", "status", "currency", "coverage"},
                {"aliases", "rewardProgramId", "annualFee", "rules", "sources", "review", "legacy"}),
    "rule": ({"category", "rate"}, {"channel", "cap", "activationRequired", "exclusions", "effectiveFrom", "effectiveTo"}),
    "cap": ({"amount", "period", "rateAfter"}, set()),
    "source": ({"url", "retrievedOn"}, set()),
    "review": ({"verifiedOn", "reviewer"}, set()),
    "legacy": ({"programId", "name"}, set()),
}


class CatalogError(Exception):
    """A catalog, candidate or source problem reported to the maintainer without a traceback."""


# ---------------------------------------------------------------------------------------------------------------------
# Validation


def _keys(kind: str, value: object, where: str, issues: list[str]) -> bool:
    required, optional = KEYS[kind]
    if not isinstance(value, dict):
        issues.append(f"{where}: must be an object")
        return False
    missing = required - value.keys()
    unknown = value.keys() - required - optional
    if missing:
        issues.append(f"{where}: missing {', '.join(sorted(missing))}")
    if unknown:
        issues.append(f"{where}: unknown field {', '.join(sorted(unknown))}")
    return not missing and not unknown


def _decimal(text: object, where: str, issues: list[str]) -> Decimal | None:
    if not isinstance(text, str) or len(text) > 32 or not DECIMAL.match(text):
        issues.append(f"{where} is not an ordinary decimal")
        return None
    value = Decimal(text)
    if len(value.normalize().as_tuple().digits) > 18:
        issues.append(f"{where} is not an ordinary decimal")
        return None
    return value


def _date(text: object, where: str, issues: list[str]) -> dt.date | None:
    if isinstance(text, str) and DATE.match(text):
        try:
            return dt.date.fromisoformat(text)
        except ValueError:
            pass
    issues.append(f"{where} is not a yyyy-mm-dd date")
    return None


def _label(text: object, where: str, issues: list[str]) -> None:
    if not isinstance(text, str) or not text.strip() or len(text) > MAX_LABEL:
        issues.append(f"{where} must be 1 to {MAX_LABEL} characters")


def _https(url: object) -> bool:
    # Whitespace and control characters never belong in a source URL (two URLs joined with a label, a pasted note).
    if not isinstance(url, str) or len(url) > 2048 or any(ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in url):
        return False
    parts = urllib.parse.urlsplit(url)
    return parts.scheme == "https" and bool(parts.hostname) and parts.username is None and parts.password is None


def _ids(kind: str, records: list, issues: list[str]) -> None:
    seen: set[str] = set()
    for record in records:
        rid = record.get("id") if isinstance(record, dict) else None
        if not isinstance(rid, str) or not ID.match(rid) or len(rid) > MAX_LABEL:
            issues.append(f"{kind} id {rid!r} is not a stable id")
        elif rid in seen:
            issues.append(f"{kind} id {rid} is duplicated")
        else:
            seen.add(rid)


def validate_catalog(catalog: object) -> list[str]:
    """Every problem in a catalog, using the same rules as CardLibraryLoader and CardLibraryValidator."""
    issues: list[str] = []
    if not _keys("catalog", catalog, "catalog", issues):
        return issues
    assert isinstance(catalog, dict)
    if catalog["schema"] != SCHEMA:
        return [f"catalog schema {catalog['schema']} is not supported"]
    if type(catalog["revision"]) is not int or catalog["revision"] < 1:
        issues.append("revision must be at least 1")
    _date(catalog["publishedOn"], "publishedOn", issues)
    sections = {name: catalog[name] if isinstance(catalog[name], list) else [] for name in ("institutions", "programs", "categories", "products")}
    for name in sections:
        if not isinstance(catalog[name], list):
            issues.append(f"{name} must be a list")
    kinds = {"institutions": "institution", "programs": "program", "categories": "category", "products": "product"}
    valid = {name: [r for i, r in enumerate(records) if _keys(kinds[name], r, f"{kinds[name]} #{i}", issues)]
             for name, records in sections.items()}
    for name, records in valid.items():
        _ids(kinds[name], records, issues)
    institutions = {r["id"] for r in valid["institutions"]}
    programs = {r["id"] for r in valid["programs"]}
    categories = {r["id"] for r in valid["categories"]}
    if "base" not in categories:
        issues.append("category base is missing")

    for inst in valid["institutions"]:
        where = f"institution {inst['id']}"
        _label(inst["name"], f"{where} name", issues)
        if not isinstance(inst["country"], str) or not COUNTRY.match(inst["country"]):
            issues.append(f"{where}: country must be ISO 3166 alpha-2")
        for alias in inst.get("aliases", []):
            _label(alias, f"{where} alias", issues)
        brand = inst.get("brandOf")
        if brand is not None and (brand not in institutions or brand == inst["id"]):
            issues.append(f"{where}: brandOf {brand} is unknown")
    for program in valid["programs"]:
        where = f"program {program['id']}"
        _label(program["name"], f"{where} name", issues)
        if program.get("institutionId") is not None and program["institutionId"] not in institutions:
            issues.append(f"{where}: institution {program['institutionId']} is unknown")
        if program["unit"] not in UNITS:
            issues.append(f"{where}: unit {program['unit']} is not known")
        elif program["unit"] == "CASH":
            if not isinstance(program.get("currency"), str) or not CURRENCY.match(program["currency"]):
                issues.append(f"{where}: cash back needs an ISO 4217 currency")
        elif program.get("currency") is not None:
            issues.append(f"{where}: points and miles have no currency")
    for category in valid["categories"]:
        _label(category["name"], f"category {category['id']} name", issues)

    legacy_seen: dict[tuple, str] = {}
    for product in valid["products"]:
        _check_product(product, institutions, programs, categories, legacy_seen, issues)
    return issues


def _check_product(product: dict, institutions: set, programs: set, categories: set, legacy_seen: dict, issues: list[str]) -> None:
    p = f"product {product['id']}"
    _label(product["name"], f"{p} name", issues)
    for alias in product.get("aliases", []):
        _label(alias, f"{p} alias", issues)
    if product["institutionId"] not in institutions:
        issues.append(f"{p}: institution {product['institutionId']} is unknown")
    if not isinstance(product["country"], str) or not COUNTRY.match(product["country"]):
        issues.append(f"{p}: country must be ISO 3166 alpha-2")
    if not isinstance(product["currency"], str) or not CURRENCY.match(product["currency"]):
        issues.append(f"{p}: currency must be ISO 4217")
    for field, allowed in (("segment", SEGMENTS), ("status", STATUSES), ("coverage", COVERAGE)):
        if product[field] not in allowed:
            issues.append(f"{p}: {field} {product[field]} is not known")
    program = product.get("rewardProgramId")
    if program is not None and program not in programs:
        issues.append(f"{p}: reward program {program} is unknown")
    if "annualFee" in product and product["annualFee"] is not None:
        fee = _decimal(product["annualFee"], f"{p} annualFee", issues)
        if fee is not None and fee > MAX_AMOUNT:
            issues.append(f"{p}: annual fee out of range")
    legacy = product.get("legacy")
    if legacy is not None and _keys("legacy", legacy, f"{p} legacy", issues):
        key = (legacy["programId"], legacy["name"])
        if key in legacy_seen:
            issues.append(f"legacy product {legacy['name']} is mapped by {legacy_seen[key]}, {product['id']}")
        legacy_seen[key] = product["id"]
    sources = product.get("sources", [])
    for i, source in enumerate(sources):
        if _keys("source", source, f"{p} source #{i}", issues):
            if not _https(source["url"]):
                issues.append(f"{p}: source must be an https URL without credentials")
            _date(source["retrievedOn"], f"{p} source date", issues)
    review = product.get("review")
    if review is not None and _keys("review", review, f"{p} review", issues):
        _date(review["verifiedOn"], f"{p} review date", issues)
        _label(review["reviewer"], f"{p} reviewer", issues)

    rules = product.get("rules", [])
    if product["coverage"] == "UNKNOWN" and rules:
        issues.append(f"{p}: unknown coverage cannot carry rules")
    if product["coverage"] in ("REVIEWED", "PARTIAL"):
        if not rules:
            issues.append(f"{p}: reviewed coverage needs rules")
        if not sources:
            issues.append(f"{p}: reviewed rules need a source")
        if review is None:
            issues.append(f"{p}: reviewed rules need a review date")
        if program is None:
            issues.append(f"{p}: reviewed rules need a reward program")
    if product["coverage"] == "REVIEWED" and not any(isinstance(r, dict) and r.get("category") == "base" for r in rules):
        issues.append(f"{p}: reviewed coverage needs a base rule")
    seen_rules: set[tuple] = set()
    for rule in rules:
        if not _keys("rule", rule, f"{p} rule", issues):
            continue
        key = (rule["category"], rule.get("channel", "ANY"), rule.get("effectiveFrom"))
        if key in seen_rules:
            issues.append(f"{p}: duplicate rule for {key[0]} {key[1]}")
        seen_rules.add(key)
        _check_rule(p, rule, categories, issues)


def _check_rule(p: str, rule: dict, categories: set, issues: list[str]) -> None:
    r = f"{p} rule {rule['category']}"
    if rule["category"] not in categories:
        issues.append(f"{r}: category is unknown")
    rate = _decimal(rule["rate"], f"{r} rate", issues)
    if rate is not None and rate > MAX_RATE:
        issues.append(f"{r}: rate must be from 0 to 1000")
    if rule.get("channel", "ANY") not in CHANNELS:
        issues.append(f"{r}: channel {rule.get('channel')} is not known")
    cap = rule.get("cap")
    if cap is not None and _keys("cap", cap, f"{r} cap", issues):
        amount = _decimal(cap["amount"], f"{r} cap amount", issues)
        after = _decimal(cap["rateAfter"], f"{r} cap rateAfter", issues)
        if amount is not None and (amount <= 0 or amount > MAX_AMOUNT):
            issues.append(f"{r}: cap amount out of range")
        if after is not None and after > MAX_RATE:
            issues.append(f"{r}: rate after cap must be from 0 to 1000")
        if after is not None and rate is not None and after > rate:
            issues.append(f"{r}: rate after cap exceeds the capped rate")
        if cap["period"] not in PERIODS:
            issues.append(f"{r}: cap period {cap['period']} is not known")
    start = _date(rule["effectiveFrom"], f"{r} effectiveFrom", issues) if rule.get("effectiveFrom") is not None else None
    end = _date(rule["effectiveTo"], f"{r} effectiveTo", issues) if rule.get("effectiveTo") is not None else None
    if start and end and end < start:
        issues.append(f"{r}: ends before it starts")
    for text in rule.get("exclusions", []):
        if not isinstance(text, str) or not text.strip() or len(text) > MAX_TERMS:
            issues.append(f"{r}: exclusion text out of range")


# ---------------------------------------------------------------------------------------------------------------------
# Reading and writing


def read_json(path: Path, limit: int = MAX_CATALOG_CHARS) -> object:
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise CatalogError(f"{path.name} cannot be read ({type(exc).__name__})") from None
    if len(text) > limit:
        raise CatalogError(f"{path.name} is larger than {limit} characters")
    try:
        return json.loads(text, parse_constant=lambda name: (_ for _ in ()).throw(CatalogError(f"{path.name}: {name} is not allowed")))
    except json.JSONDecodeError as exc:
        raise CatalogError(f"{path.name} is not valid JSON (line {exc.lineno})") from None


def write_json(path: Path, value: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


# ---------------------------------------------------------------------------------------------------------------------
# Merge: reviewed additions and corrections become one new revision, or nothing changes.

CANDIDATE_KEYS = {"note", "institutions", "programs", "categories", "products", "corrections"}
CORRECTION_KEYS = {"productId", "set", "reason", "source"}
CORRECTABLE = {"name", "aliases", "status", "rewardProgramId", "annualFee", "coverage", "rules", "sources", "review", "segment"}
# A correction names exactly one target: a product (the usual case), a program or an institution.
CORRECTION_TARGETS = {"productId": ("products", CORRECTABLE), "programId": ("programs", {"name"}),
                      "institutionId": ("institutions", {"name", "legalIssuer", "aliases"})}


def merge(catalog: dict, candidate: dict, published_on: str) -> tuple[dict, list[str]]:
    """The next revision with the candidate applied, plus every problem; problems mean the catalog must not change."""
    issues: list[str] = []
    if not isinstance(candidate, dict) or candidate.keys() - CANDIDATE_KEYS:
        return catalog, ["candidate: unknown field " + ", ".join(sorted(set(candidate) - CANDIDATE_KEYS)) if isinstance(candidate, dict) else "candidate must be an object"]
    result = json.loads(json.dumps(catalog))
    for section in ("institutions", "programs", "categories", "products"):
        existing = {r["id"] for r in result[section]}
        for record in candidate.get(section, []):
            rid = record.get("id") if isinstance(record, dict) else None
            if rid in existing:
                issues.append(f"{section[:-1]} {rid} already exists; change it with a correction")
                continue
            result[section].append(record)
            existing.add(rid)
    by_section = {section: {r["id"]: r for r in result[section]} for section in ("products", "programs", "institutions")}
    for i, correction in enumerate(candidate.get("corrections", [])):
        where = f"correction #{i}"
        keys = set(correction) if isinstance(correction, dict) else set()
        named = [k for k in CORRECTION_TARGETS if k in keys]
        if len(named) != 1 or keys != {named[0], "set", "reason", "source"}:
            issues.append(f"{where}: needs exactly one of productId, programId or institutionId, plus set, reason and source")
            continue
        section, allowed = CORRECTION_TARGETS[named[0]]
        target = by_section[section].get(correction[named[0]])
        if target is None:
            issues.append(f"{where}: {section[:-1]} {correction[named[0]]} does not exist")
            continue
        if not isinstance(correction["set"], dict) or not correction["set"] or correction["set"].keys() - allowed:
            issues.append(f"{where}: may set only {', '.join(sorted(allowed))}")
            continue
        _label(correction["reason"], f"{where} reason", issues)
        if not isinstance(correction["source"], dict) or not _https(correction["source"].get("url")):
            issues.append(f"{where}: needs an https source")
            continue
        for field, value in correction["set"].items():
            if value is None:
                target.pop(field, None)
            else:
                target[field] = value
    result["revision"] = catalog["revision"] + 1
    result["publishedOn"] = published_on
    issues += validate_catalog(result)
    return result, issues


# ---------------------------------------------------------------------------------------------------------------------
# Coverage: frozen issuer inventories reconciled with the catalog.


def coverage(catalog: dict, inventory: dict) -> tuple[list[dict], list[str]]:
    """Per-institution counts and every reconciliation problem."""
    products = {p["id"]: p for p in catalog["products"]}
    rows, issues = [], []
    for inst in inventory.get("institutions", []):
        iid = inst.get("id")
        items = inst.get("items", [])
        if not items:
            issues.append(f"{iid}: inventory is empty or missing")
        counts = {"REVIEWED": 0, "PARTIAL": 0, "UNKNOWN": 0, "skipped": 0, "blocked": 0}
        for item in items:
            disposition = item.get("disposition")
            if disposition == "product":
                product = products.get(item.get("productId"))
                if product is None:
                    issues.append(f"{iid}: inventory item {item.get('name')!r} has no catalog product")
                    continue
                if product["institutionId"] != iid:
                    issues.append(f"{iid}: {product['id']} belongs to {product['institutionId']}")
                counts[product["coverage"]] += 1
            elif disposition == "skipped_non_reward":
                counts["skipped"] += 1
            elif disposition == "blocked":
                if not item.get("reason"):
                    issues.append(f"{iid}: blocked item {item.get('name')!r} has no reason")
                counts["blocked"] += 1
            else:
                issues.append(f"{iid}: inventory item {item.get('name')!r} has no disposition")
        rows.append({"institution": iid, "country": inst.get("country"), "inventory": len(items),
                     "source": inst.get("inventoryUrl"), "fetchedOn": inst.get("fetchedOn"), **counts})
    return rows, issues


def coverage_markdown(rows: list[dict]) -> str:
    lines = ["| Region | Institution | Inventory | Reviewed | Partial | Unknown | Not reward | Blocked |",
             "|---|---|---|---|---|---|---|---|"]
    for row in sorted(rows, key=lambda r: (r["country"] or "", r["institution"] or "")):
        lines.append(f"| {row['country']} | {row['institution']} | {row['inventory']} | {row['REVIEWED']} | {row['PARTIAL']} | "
                     f"{row['UNKNOWN']} | {row['skipped']} | {row['blocked']} |")
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------------------------------------------------------------
# Fetch: snapshot reviewed public sources; a changed hash is a review-needed candidate, never an automatic edit.

MAX_REDIRECTS = 5
MAX_BYTES = 5 * 1024 * 1024
TIMEOUT_SECONDS = 20
USER_AGENT = "MileStoneCatalogAuthoring/1"
INJECTION_MARKERS = ("ignore previous instructions", "ignore all previous", "system prompt", "you are an ai", "assistant:")


NAT64 = ipaddress.ip_network("64:ff9b::/96")


def public_addresses(host: str, resolve: Callable[[str], list[str]]) -> list[str]:
    """The addresses the host resolves to when every one is a public unicast address, otherwise an empty list."""
    try:
        addresses = resolve(host)
    except OSError:
        return []
    for text in addresses:
        address = ipaddress.ip_address(text.split("%", 1)[0])
        if not address.is_global or address.is_multicast:
            return []
        # An IPv6 address that carries an IPv4 one (mapped, or NAT64 64:ff9b::/96) is judged by the IPv4 inside.
        if isinstance(address, ipaddress.IPv6Address):
            inner = address.ipv4_mapped or (ipaddress.IPv4Address(int(address) & 0xFFFFFFFF) if address in NAT64 else None)
            if inner is not None and (not inner.is_global or inner.is_multicast):
                return []
    return addresses


def _resolve(host: str) -> list[str]:
    return sorted({info[4][0] for info in socket.getaddrinfo(host, 443, proto=socket.IPPROTO_TCP)})


def _allowed(url: str, hosts: set[str], resolve: Callable[[str], list[str]]) -> tuple[str | None, list[str]]:
    """(None, checked addresses) when the URL may be fetched, otherwise (the reason it may not, [])."""
    if not _https(url):
        return "not an https URL without credentials", []
    parts = urllib.parse.urlsplit(url)
    host = (parts.hostname or "").lower()
    try:
        port = parts.port
    except ValueError:
        return "invalid port", []
    if port not in (None, 443):
        return "non-default port", []
    if host not in hosts:
        return f"host {host} is not a reviewed source host", []
    try:
        ipaddress.ip_address(host)
        return "literal IP address", []
    except ValueError:
        pass
    addresses = public_addresses(host, resolve)
    if not addresses:
        return f"host {host} does not resolve to public addresses only", []
    return None, addresses


class PinnedHTTPSConnection(http.client.HTTPSConnection):
    """HTTPS to one of the addresses already checked for the host, so a second DNS answer is never used.

    The certificate is still checked against the hostname, never against the address.
    """

    def __init__(self, host: str, addresses: list[str], timeout: float) -> None:
        self._tls = ssl.create_default_context()
        super().__init__(host, 443, timeout=timeout, context=self._tls)
        self._addresses = addresses

    def connect(self) -> None:
        failure: OSError = OSError("no checked address")
        for address in self._addresses:
            try:
                sock = socket.create_connection((address.split("%", 1)[0], 443), self.timeout)
            except OSError as exc:
                failure = exc
                continue
            try:
                self.sock = self._tls.wrap_socket(sock, server_hostname=self.host)
                return
            except OSError as exc:
                sock.close()
                failure = exc
        raise failure


def _open(url: str, addresses: list[str]) -> http.client.HTTPResponse:
    """The response as sent: http.client never follows a redirect, forwards a cookie or uses a proxy."""
    parts = urllib.parse.urlsplit(url)
    target = (parts.path or "/") + (f"?{parts.query}" if parts.query else "")
    connection = PinnedHTTPSConnection(parts.hostname or "", addresses, TIMEOUT_SECONDS)
    connection.request("GET", target, headers={"User-Agent": USER_AGENT, "Accept": "text/html", "Connection": "close"})
    return connection.getresponse()


def refuse_proxy() -> None:
    """A proxy resolves names itself, so the checked address could not be the one contacted."""
    for name in ("HTTPS_PROXY", "https_proxy", "ALL_PROXY", "all_proxy"):
        if os.environ.get(name):
            raise CatalogError(f"{name} is set: a proxy resolves host names itself, so checked addresses cannot be "
                               "enforced; unset it to fetch sources")


def fetch_source(url: str, hosts: set[str], *, opener: Callable = _open, resolve: Callable = _resolve) -> dict:
    """Fetch one reviewed source with every redirect re-checked; returns a snapshot entry, never raises for the page."""
    seen: list[str] = []
    current = url
    for _ in range(MAX_REDIRECTS + 1):
        reason, addresses = _allowed(current, hosts, resolve)
        if reason:
            return {"url": url, "status": "rejected", "reason": reason, "chain": seen + [current]}
        if current in seen:
            return {"url": url, "status": "rejected", "reason": "redirect loop", "chain": seen + [current]}
        seen.append(current)
        try:
            response = opener(current, addresses)
            code = response.status
            body = response.read(MAX_BYTES + 1) if code == 200 else b""
        except (OSError, ValueError, http.client.HTTPException) as exc:
            # The HTTP library refuses some URLs (control characters, bad ports) after our checks; one source never
            # stops the whole snapshot. A certificate error is both an OSError and a ValueError, and counts as the first.
            refused = isinstance(exc, (ValueError, http.client.InvalidURL)) and not isinstance(exc, OSError)
            return {"url": url, "status": "rejected" if refused else "unreachable", "reason": type(exc).__name__, "chain": seen}
        if code in (301, 302, 303, 307, 308):
            location = response.headers.get("Location")
            if not location:
                return {"url": url, "status": "rejected", "reason": "redirect without location", "chain": seen}
            current = urllib.parse.urljoin(current, location)
            continue
        if code != 200:
            return {"url": url, "status": "unreachable", "reason": f"HTTP {code}", "chain": seen}
        if len(body) > MAX_BYTES:
            return {"url": url, "status": "rejected", "reason": "response larger than limit", "chain": seen}
        text = body.decode("utf-8", errors="replace").lower()
        return {"url": url, "status": "ok", "finalUrl": current, "chain": seen, "bytes": len(body),
                "sha256": hashlib.sha256(body).hexdigest(),
                "flags": [marker for marker in INJECTION_MARKERS if marker in text]}
    return {"url": url, "status": "rejected", "reason": "too many redirects", "chain": seen}


def snapshot(sources: dict, previous: dict | None, today: str, **fetch_options) -> dict:
    entries = []
    for source in sources.get("sources", []):
        hosts = {h.lower() for h in sources.get("allowedHosts", {}).get(source.get("institution"), [])}
        entry = fetch_source(source["url"], hosts, **fetch_options)
        entries.append({"institution": source.get("institution"), "fetchedOn": today, **entry})
    before = {e["url"]: e.get("sha256") for e in (previous or {}).get("entries", []) if e.get("status") == "ok"}
    changed = [e["url"] for e in entries if e.get("status") == "ok" and e["url"] in before and before[e["url"]] != e["sha256"]]
    failed = [e["url"] for e in entries if e.get("status") != "ok"]
    return {"takenOn": today, "entries": entries, "reviewNeeded": sorted(set(changed + failed))}


# ---------------------------------------------------------------------------------------------------------------------
# From research: a dated research file becomes a reviewable candidate and a frozen inventory.


def _slug(text: str) -> str:
    text = text.lower().replace("&", " and ").replace("+", " plus ")
    text = re.sub(r"[®™℠]", "", text)
    return re.sub(r"[^a-z0-9]+", "-", text).strip("-")[:80].strip("-")


MOJIBAKE = re.compile("[ÂÃâ][\u0080-¿‘-›€ŒœŠšŸŽžƒˆ˜]")


def repair_text(text: object) -> object:
    """Undo UTF-8 text that was decoded as Windows-1252 ("Â®" back to "®"); text that does not decode is unchanged."""
    if not isinstance(text, str) or not MOJIBAKE.search(text):
        return text
    try:
        return text.encode("cp1252").decode("utf-8")
    except UnicodeError:
        return text


def clean_name(text: object) -> object:
    """A display name without mis-decoding, trademark marks, replacement characters or repeated spaces."""
    if not isinstance(text, str):
        return text
    text = repair_text(text).replace(" ", " ")
    return re.sub(r"\s{2,}", " ", re.sub("[®™℠�]", "", text)).strip()


def _clean_research(research: dict) -> dict:
    research = json.loads(json.dumps(research))
    for inst in research.get("institutions", []):
        inst["inventory"] = [clean_name(n) for n in inst.get("inventory", [])]
        inst["skipped_non_reward"] = [clean_name(n) for n in inst.get("skipped_non_reward", [])]
        for record in inst.get("blocked", []) + inst.get("products", []):
            record["name"] = clean_name(record.get("name"))
    return research


# Loyalty programs that several issuers' cards earn (hotel, airline and coalition programs), keyed by the slug of the
# program name as issuers write it. Each becomes one program without an institution. Extend this list by review.
SHARED_PROGRAMS = {
    "aeroplan": "aeroplan",
    "avios": "avios",
    "american-airlines-aadvantage": "aadvantage",
    "atmos-rewards": "atmos-rewards",
    "choice-privileges": "choice-privileges",
    "delta-skymiles": "delta-skymiles",
    "hilton-honors": "hilton-honors",
    "ihg-one-rewards": "ihg-one-rewards",
    "marriott-bonvoy": "marriott-bonvoy",
    "southwest-rapid-rewards": "southwest-rapid-rewards",
    "united-mileageplus": "united-mileageplus",
    "westjet-rewards": "westjet-rewards",
    "world-of-hyatt": "world-of-hyatt",
    "scene-plus": "scene-plus",
}


def from_research(research: dict, catalog: dict, currency: dict[str, str]) -> tuple[dict, dict, list[str]]:
    """A candidate (new records plus corrections to legacy records) and an inventory, with any problem found."""
    research = _clean_research(research)
    issues: list[str] = []
    institutions = {r["id"]: r for r in catalog["institutions"]}
    programs = {r["id"]: r for r in catalog["programs"]}
    products = {r["id"]: r for r in catalog["products"]}
    legacy_by_name = {p["legacy"]["name"].lower(): p for p in catalog["products"] if p.get("legacy")}
    candidate = {"note": "research import", "institutions": [], "programs": [], "products": [], "corrections": []}
    inventory = {"institutions": []}
    for inst in research.get("institutions", []):
        iid, country = inst["id"], inst["country"]
        money = currency.get(country)
        if money is None:
            issues.append(f"{iid}: no currency for country {country}")
            continue
        if iid not in institutions:
            record = {"id": iid, "name": clean_name(inst["name"]), "country": country}
            if inst.get("legal_issuer"):
                record["legalIssuer"] = clean_name(inst["legal_issuer"])
            candidate["institutions"].append(record)
            institutions[iid] = record
        items = []
        for product in inst.get("products", []):
            pid, record, issue = _research_product(iid, country, money, product, programs, products, legacy_by_name, candidate)
            if issue:
                issues.append(issue)
                items.append({"name": product.get("name"), "disposition": "blocked", "reason": issue})
                continue
            items.append({"name": product["name"], "disposition": "product", "productId": pid})
        for name in inst.get("skipped_non_reward", []):
            items.append({"name": name, "disposition": "skipped_non_reward"})
        for blocked in inst.get("blocked", []):
            items.append({"name": blocked.get("name"), "disposition": "blocked", "reason": blocked.get("reason") or "unspecified",
                          "url": blocked.get("url")})
        names = {i["name"] for i in items}
        for name in inst.get("inventory", []):
            if name not in names:
                items.append({"name": name, "disposition": "blocked", "reason": "listed in the inventory but not researched"})
        inventory["institutions"].append({"id": iid, "country": country, "inventoryUrl": inst.get("inventory_url"),
                                          "fetchedOn": inst.get("inventory_fetched_on"), "items": items})
    return candidate, inventory, issues


def _research_product(iid, country, money, product, programs, products, legacy_by_name, candidate):
    name = product.get("name") or ""
    url = product.get("url")
    fetched = product.get("fetched_on")
    if not _https(url) or not isinstance(fetched, str) or not DATE.match(fetched):
        return None, None, f"{iid}: {name!r} lacks an https source or date"
    program = product.get("program") or {}
    unit = program.get("unit")
    if unit not in UNITS or not program.get("name"):
        return None, None, f"{iid}: {name!r} lacks a reward program"
    prefix = iid.split(".", 1)[1]
    program_slug = _slug(clean_name(program["name"]))
    program_id = f"{prefix}.{program_slug}"
    # "Chase Ultimate Rewards" is the existing "Ultimate Rewards": reuse a program of the same institution and unit
    # whose name matches once the institution's own id word is set aside.
    short = program_slug.removeprefix(prefix + "-")
    same = [p for p in programs.values() if p.get("institutionId") == iid and p.get("unit") == unit
            and _slug(p["name"]).removeprefix(prefix + "-") == short]
    if len(same) == 1:
        program_id = same[0]["id"]
    # A loyalty program shared by several issuers (a hotel or airline) is one program, listed in the shared registry.
    shared_id = SHARED_PROGRAMS.get(program_slug) or SHARED_PROGRAMS.get(short)
    if shared_id:
        program_id = shared_id
    # One name used for two units (cash and points versions of a bank's rewards) becomes two programs.
    if program_id in programs and programs[program_id].get("unit") != unit:
        program_id = f"{program_id}-{unit.lower()}"
    if program_id not in programs:
        record = {"id": program_id, "name": clean_name(program["name"]), "unit": unit}
        if not shared_id:
            record["institutionId"] = iid
        if unit == "CASH":
            record["currency"] = money
        candidate["programs"].append(record)
        programs[program_id] = record
    rules, dropped = [], []
    for rule in product.get("rules", []):
        converted = _research_rule(rule, unit)
        if converted is None:
            dropped.append(rule.get("category"))
        elif any(r["category"] == converted["category"] and r.get("channel", "ANY") == converted.get("channel", "ANY") for r in rules):
            dropped.append(converted["category"])
        else:
            rules.append(converted)
    has_base = any(r["category"] == "base" for r in rules)
    reviewed = bool(product.get("complete")) and has_base and not dropped
    coverage_state = "REVIEWED" if reviewed else ("PARTIAL" if rules else "UNKNOWN")
    fields = {
        "rewardProgramId": program_id,
        "coverage": coverage_state,
        "rules": rules if rules else None,
        "sources": [{"url": url, "retrievedOn": fetched}] if rules else None,
        "review": {"verifiedOn": fetched, "reviewer": "publisher research"} if rules else None,
        "annualFee": product.get("annual_fee") if isinstance(product.get("annual_fee"), str) and DECIMAL.match(product["annual_fee"]) else None,
        "status": "CURRENT",
    }
    if coverage_state == "UNKNOWN":
        fields["rewardProgramId"] = program_id
    # A renamed product names its earlier name explicitly ("legacy_name"); it is never inferred from similarity alone.
    renamed = product.get("legacy_name")
    legacy = (legacy_by_name.get(renamed.lower()) if isinstance(renamed, str) else None) \
        or legacy_by_name.get(name.lower()) or _legacy_match(name, legacy_by_name, iid)
    if legacy is not None:
        candidate["corrections"].append({"productId": legacy["id"], "set": fields, "reason": "issuer page research",
                                         "source": {"url": url, "retrievedOn": fetched}})
        return legacy["id"], legacy, None
    pid = f"{iid}.{_slug(name)}"
    if pid in products:
        return None, None, f"{iid}: {name!r} would duplicate product id {pid}"
    # A product billed in another currency (a U.S. dollar card from a Canadian bank) states it explicitly.
    own = product.get("currency")
    record = {"id": pid, "institutionId": iid, "country": country, "name": name, "segment": product.get("segment", "PERSONAL"),
              "status": "CURRENT", "currency": own if isinstance(own, str) and CURRENCY.match(own) else money}
    record.update({k: v for k, v in fields.items() if v is not None})
    candidate["products"].append(record)
    products[pid] = record
    return pid, record, None


def _legacy_match(name: str, legacy_by_name: dict, iid: str):
    """A legacy product whose name, stripped of marks and issuer words, equals this one; None when not exact."""
    def core(text: str) -> str:
        words = [w for w in _slug(text).split("-") if w not in {"the", "card", "credit", "from", "american", "express", "chase", "visa", "signature", "mastercard"}]
        return "-".join(words)
    target = core(name)
    matches = [p for p in legacy_by_name.values() if p["institutionId"] == iid and core(p["legacy"]["name"]) == target]
    return matches[0] if len(matches) == 1 else None


def _research_rule(rule: dict, unit: str) -> dict | None:
    rate = rule.get("rate")
    if not isinstance(rate, str) or not DECIMAL.match(rate):
        return None
    value = Decimal(rate)
    if unit == "CASH":
        value = value / Decimal(100)
    out = {"category": rule.get("category"), "rate": _plain(value)}
    channel = rule.get("channel") or "ANY"
    if channel not in CHANNELS:
        return None
    if channel != "ANY":
        out["channel"] = channel
    cap = rule.get("cap")
    if cap:
        after = cap.get("rate_after")
        if not (isinstance(cap.get("amount"), str) and DECIMAL.match(cap["amount"]) and isinstance(after, str) and DECIMAL.match(after)
                and cap.get("period") in PERIODS):
            return None
        after_value = Decimal(after) / Decimal(100) if unit == "CASH" else Decimal(after)
        out["cap"] = {"amount": cap["amount"], "period": cap["period"], "rateAfter": _plain(after_value)}
    if isinstance(rule.get("activation_required"), bool):
        out["activationRequired"] = rule["activation_required"]
    notes = [repair_text(n).replace(" ", " ") for n in (rule.get("note"),) if isinstance(n, str) and n.strip()]
    if rule.get("rotating"):
        notes.append("rotating or chosen category")
    if notes:
        out["exclusions"] = [n.strip()[:MAX_TERMS] for n in notes]
    if rule.get("rotating"):
        return None
    return out


def _plain(value: Decimal) -> str:
    text = format(value.normalize(), "f")
    return text if "." not in text else text.rstrip("0").rstrip(".") or "0"


# ---------------------------------------------------------------------------------------------------------------------
# Command line


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    v = sub.add_parser("validate")
    v.add_argument("bundle", type=Path)
    c = sub.add_parser("coverage")
    c.add_argument("bundle", type=Path)
    c.add_argument("inventory", type=Path)
    c.add_argument("--markdown", type=Path)
    m = sub.add_parser("merge")
    m.add_argument("bundle", type=Path)
    m.add_argument("candidate", type=Path)
    m.add_argument("--out", type=Path, required=True)
    m.add_argument("--date", required=True)
    f = sub.add_parser("fetch")
    f.add_argument("sources", type=Path)
    f.add_argument("--snapshot", type=Path, required=True)
    f.add_argument("--previous", type=Path)
    r = sub.add_parser("from-research")
    r.add_argument("research", type=Path, nargs="+")
    r.add_argument("--bundle", type=Path, required=True)
    r.add_argument("--candidate", type=Path, required=True)
    r.add_argument("--inventory", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        return _run(args)
    except CatalogError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2


def _run(args: argparse.Namespace) -> int:
    if args.command == "validate":
        issues = validate_catalog(read_json(args.bundle))
        for issue in issues:
            print(issue)
        print(f"{args.bundle.name}: {'valid' if not issues else f'{len(issues)} problems'}")
        return 1 if issues else 0
    if args.command == "coverage":
        rows, issues = coverage(read_json(args.bundle), read_json(args.inventory))
        text = coverage_markdown(rows)
        if args.markdown:
            args.markdown.write_text(text, encoding="utf-8", newline="\n")
        print(text, end="")
        for issue in issues:
            print(issue)
        return 1 if issues else 0
    if args.command == "merge":
        if not DATE.match(args.date):
            raise CatalogError("--date must be yyyy-mm-dd")
        result, issues = merge(read_json(args.bundle), read_json(args.candidate), args.date)
        if issues:
            quarantine = args.out.with_name(args.out.name + ".rejected.json")
            write_json(quarantine, {"issues": issues, "candidate": str(args.candidate)})
            for issue in issues:
                print(issue)
            print(f"rejected: {len(issues)} problems; {args.out.name} unchanged; details in {quarantine.name}")
            return 1
        write_json(args.out, result)
        print(f"revision {result['revision']} written to {args.out}")
        return 0
    if args.command == "fetch":
        refuse_proxy()
        previous = read_json(args.previous) if args.previous and args.previous.is_file() else None
        result = snapshot(read_json(args.sources), previous, dt.date.today().isoformat())
        write_json(args.snapshot, result)
        print(f"{len(result['entries'])} sources, {len(result['reviewNeeded'])} need review")
        return 0
    if args.command == "from-research":
        # Several research files combine into one; a later file's entry for an institution replaces an earlier one.
        combined: dict[str, dict] = {}
        for path in args.research:
            for inst in read_json(path).get("institutions", []):
                combined[inst["id"]] = inst
        research = {"institutions": list(combined.values())}
        catalog = read_json(args.bundle)
        candidate, inventory, issues = from_research(research, catalog, {"US": "USD", "CA": "CAD"})
        write_json(args.candidate, candidate)
        write_json(args.inventory, inventory)
        for issue in issues:
            print(issue)
        print(f"{len(candidate['products'])} new products, {len(candidate['corrections'])} corrections, {len(issues)} problems")
        return 0
    raise CatalogError(f"unknown command {args.command}")


if __name__ == "__main__":
    raise SystemExit(main())
