# Documentation Audit | v0.6 Phase 1

**Date**: 2026-11-22
**Mode**: audit only
**Scope**: Active v0.6 release documents and changed living handbook/index references.

## Inventory

The repository audit helper inventoried seven existing files under `docs/releases/v0/v0.6/`: the gap ledger, plan, Search evidence, two issuer-policy metadata records, plan-review record and phase history. Raw inventory and inbound-reference observations are retained under `reports/offers-foundation/docs-audit/`. This report is the eighth active release document. The helper's root-relative layout labels were null, so lifespan classification was checked against actual paths rather than inferred from those labels.

## Classification

All eight documents describe unfinished v0.6 work or its prerequisites and belong in the active release tree. The overview source, manifest and generated HTML remain living handbook material. DEVLOG and todos remain living navigation/progress indexes. No document is eligible for archiving while the release is unfinished.

## References and Disposition

The reference helper reports ledger references from CHANGELOG and self-references from its generated inventory. It is an inbound path scan, not a complete Markdown link validator. Changed Markdown links were checked separately against local destinations before commit. The new DEVLOG and dashboard links point to the active phase history, plan and ledger. No files are moved, deleted or rewritten for layout cleanup; no new ignore rules are required.

## Limits

This audit does not certify every historical documentation link, private capture or future release plan. v0.6 issuer admission, storage, enrollment and release gates remain open.
