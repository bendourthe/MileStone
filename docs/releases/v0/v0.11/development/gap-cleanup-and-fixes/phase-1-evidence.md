# Phase 1 Evidence: Register Triage

Plan: `docs/releases/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md`, Phase 1 (T001, T002).

## Verification

| Check | Command | Result |
|---|---|---|
| Open headings match the header | the PowerShell count in the plan's Verification Expectation | 48, equal to `**Open items**: 48` and to the Summary total (2 NI, 38 DF, 4 MT, 4 QG) |
| Every resolved entry has a Resolution line | script over `### Resolved Items` | 9 of 9 |
| Register parses | `python ~/.nexus-hub/scripts/minor_close.py carry --plan <plan> --dry-run` | refused with `approval-not-covered` (the carry approval is asked at the end); no `ledger-unparsed` |
| Text safety | `python ~/.nexus-hub/scripts/validate_unicode_safety.py --strict --root . --path docs/releases/v0/v0.11/known-gaps.md` | exit 0 |
| Fast checks | `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

## Evidence followed to its source

| Entry | Source checked |
|---|---|
| DF-8 (G06) | `git show --stat dc22b8a`: "treat narrow numeric digit boxes with no length limit as a code"; CHANGELOG 0.10.1, Fixed; v0.10 last-phase evidence, v0.10.1 line: "every program refreshed without Retry" |
| DF-30 (G46) | commit message of `dc22b8a`: "BridgeFixtureTest passed 75 of 75 on the emulator" |
| DF-21 (G15) | `git show --stat 3221e79` changes `.github/workflows/ci.yml`; the emulator job is still there |

## Disposition

- **Resolved with evidence:** DF-8 (G06), DF-12 (G11), DF-29 (G41), DF-30 (G46), and DF-47 (the Amex half of G17, split from DF-9).
- **Won't fix (D8):** DF-11 (G08), DF-15 (G18), DF-22 (G25), DF-23 (G26).
- **Narrowed:** DF-9 (G17, Capital One only), DF-21 (G15, private fixture tests only).
- **Reworded:** DF-17 (G20), DF-27 (G35), DF-39, DF-45.

## Cuts

None.
