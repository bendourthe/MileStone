# CI and Release Operations

## Validation

Run in Windows PowerShell from the repository root with Python 3.11 or later, JDK 17, the Android SDK and the validation dependencies installed. Full validation also requires Chromium through Playwright and Gitleaks or the pinned, preloaded Docker image. Use the same reports directory for full, platform and report so unit and emulator coverage share evidence.

```powershell
python scripts/validate.py --profile fast --quiet
python scripts/validate.py --profile full --reports-dir reports/release-validation --quiet
$env:ANDROID_SERIAL = "emulator-5554"
python scripts/validate.py --profile platform --reports-dir reports/release-validation --quiet
python scripts/validate.py --profile report --reports-dir reports/release-validation --quiet
```

Expected result: each profile exits zero and the report summary reads PASS. Stop after a failed command and inspect its summary and retained command log. The platform profile verifies the assigned emulator before running destructive connected tests. Never select the owner's physical phone for connected tests. Install owner updates only with `adb install -r`, preserving data.

Full validation saves complete unit execution data and the uninstrumented debug class hashes. Platform validation adds fresh emulator execution data to a standalone JaCoCo report using those same class bytes. The combined report must retain the unit denominator and meet an unrounded 80 percent line-coverage floor. Missing, stale or incompatible evidence fails. Filtered unit runs replace execution data; run complete full validation again before pairing coverage. The optimized, uninstrumented Search benchmark retains its separate 200 ms p95 limit.

## Publication

Each non-final plan phase ends with one local commit and no push. After the final local gate, publish the completed branch once under recorded authority and open its integration pull request. CI validates the pull-request merge result. Wait for the required `CI result` before merging. Feature work merges through develop; release work follows the approved develop-to-main sequence. Tagging and release publication remain separate authorized operations.

The source-only release profile packages a clean committed candidate without signing, rerunning validation or publishing:

```powershell
python scripts/validate.py --profile release --reports-dir reports/release-validation --quiet
```

## External Settings

Read-only inspection on 2026-11-25 confirms that develop and main both require pull requests and the single context `CI result`. Administrator enforcement is enabled; force pushes and branch deletion are disabled. No matrix-leg context is required. Automatic merged-branch deletion is disabled. No settings were changed by implementation.

The required-check `strict` setting is false on both branches. Before merging, compare the pull request's validated base revision with the current protected-branch revision. If the base moved, refresh and validate the new merge result before merging. A previous green result does not qualify a different merge result. Merge-queue availability, organization fork policy and billing settings were not changed or inferred from workflow files; repository maintainers own them.

The workflow uses standard hosted Ubuntu runners, explicit read-only repository permissions, immutable action references, fork-safe cache writes and no privileged pull-request trigger. Reports upload on every result with seven-day retention. Validation runs only on pull requests, so no duplicate complete suite runs on ordinary pushes or after merge. This repository has no deployment stage in the validation workflow.

## Failure Recovery

Inspect `reports/summary.md`, group results, command logs, environment metadata and the exported JUnit, coverage and SARIF files. Preserve the original failure. Reproduce a hosted failure locally before changing or republishing; do not rerun blindly. If the failure cannot be reproduced, record the observed environment difference and retain the gate. A failed release operation stops publication and returns to the integration workflow. Neither local proof nor a successful retry alone establishes release completion.
