# Verification and Offers Corrections

## Owner Findings

The installed update still fails Amex and Hyatt sign-in. The owner reports a text-verification step during the last Amex sign-in and requests detection of the actual supported path rather than repeated retries. The Programs icon is accepted. Offers needs program logos and card artwork, and Chase still shows no loaded offers. The Amex Business Platinum airline credit appears in both Search and Benefits without progress.

## Owner Mapping Amendment

The owner rejected the request to map the same Chase cards again. The app must reuse its Benefits cards and public catalog of issuer names, canonical display names and images. The implementation now creates a separate CATALOG association only from complete inventories in one connection and a product/ending signature that is unique in both directions. It does not create or merge cards, infer ownership from names alone or overwrite confirmed links. The previously pending manual matching request is withdrawn.

## Work

- [x] Verify resumed code-only pages, text-reading permission boundaries, delivery selection and app-approval handoff in unit and real WebView tests.
- [x] Verify that persistent password forms do not receive an automatic second submit.
- [x] Verify artwork in program, card, summary and individual offer tiles at ordinary and large text sizes. The initially transitional program screenshot is retained as rejected evidence; a synchronized repeat and explicit logo assertion pass, and the settled program image is inspected.
- [x] Show incomplete offer counts without presenting an unchecked read as a confirmed zero.
- [x] Show an explicit unread-progress state when a credit has no numeric tracker values.
- [x] Inspect existing phone diagnostics for the latest Amex/Hyatt outcomes and Chase link/read states, with no new capture or repeated refresh.
- [ ] Resolve the actual Amex airline-credit source fields after sign-in succeeds; preserve unknown values until observed.
- [ ] Install the tested new build and obtain live acceptance of the affected flows.

- [x] Reconcile existing card identities automatically using the same complete connection inventories and public catalog aliases; validate database boundaries and actual source-to-store loading.
- [x] Verify accepted/rejected inventory scheduling, code-wait rediscovery and stopped-sign-in retry behavior in the full JVM gate.

## Source Findings

Two new pure bridge tests fail against the earlier state logic: a resumed verification page is not allowed to await an authorized code before a current-session password submission, and code fields are not watched when text reading is off. The delivery detector also requires SMS wording plus a masked number or code label. The correction separates detection from permission and handles a single visible text-delivery route through the rendered send control. Multiple destinations and app approval become explicit user steps. The old duplicate password-submit path is removed.

The preserved fix-worktree captures contain four Amex pages, none with an airline-credit tracker or listed airline entry under the current selectors. The count-only probe prints no page content or amounts. This evidence cannot prove the current airline-credit layout or that the source is repaired. The previous Search fix displays known tracker data; this reported entry still lacks a source tracker. An unread-progress notice is honest display, not completed source qualification.

## Evidence and Gates

The first broad run is retained in reports/owner-acceptance-corrections-20261125/verification-artwork-first.log. Its initial full JVM result contains 707 cases and one help-text assertion failure; no final local or live acceptance is claimed. The pending phone action is USB reconnect/unlock for existing safe diagnostics. No new captured page is requested. Release, native record repair, scanner scope, hosted latency and remaining v0.6-v0.8 work stay open.


## Current Local Gate

The final installation gate records 717 JVM cases, zero failures/errors and 14 existing skips, lint with zero errors and five current-build native smoke cases without failures/errors/skips. Earlier staged passing runs retain 17 verification/UI cases and 20 catalog/source/UI cases, including a real Room source-to-store read that loads existing cards without owner confirmation. The failed broad run, test compilation failures, invalid synthetic hash and initially incorrect retry-call assertion remain retained and corrected; none is erased or called green. Current evidence is reports/owner-acceptance-corrections-20261125/third-correction-qualified, verification-artwork-corrected-results and catalog-reconciliation-first-results. The APK checksum is f8242d3dbf72a336c64e7d782e6d60ebdb218352572b0ae066058ddf22772e2c.

The first phone installation attempt for this build failed because the device disconnected. USB reconnect/unlock is pending, with no manual card mapping or capture requested. Privacy-safe earlier live logs still show three pending Chase sources and no new Amex/Hyatt sign-in attempts after the earlier stopped attempts. Live automatic association and actual verification paths remain to be observed on the new build. Search now distinguishes unread credit progress; actual airline-credit source fields are not claimed repaired.


## Superseding Installed Checkpoint

The installation wait above is historical. The f824 build was installed and all three Chase sources linked automatically; the subsequent [startup and snapshot correction](startup-snapshot-corrections-20261125.md) is qualified and installed too. Current proof and remaining manual/live/source gates are in that record. No repeated card mapping or capture is requested.
