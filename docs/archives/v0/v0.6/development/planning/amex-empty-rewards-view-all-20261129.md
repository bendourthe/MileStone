# Amex Empty Rewards Fallback

## Evidence

The installed qualified source reads three Amex cards but the fourth fails after a confirmed card switch: Rewards has zero trackers and zero listed entries, its existing Benefits View all link is present, and the page does not reach its bottom before the current timeout. The safe receipt is reports/refresh-selection-followup-20261126/phone-installed-startup-222142.json. This does not identify the failed card as the owner's changed product.

## Implementation

Reproduce the actual switched/empty/growing Rewards shape in the existing synthetic WebView fixture path. At the existing page deadline, allow only the already qualified Benefits View all link when the selected card matches the requested card, no tracker content remains, no activity navigation is pending, and a second page is allowed. Preserve nonce, route, card-switch and original whole-read budget checks. This is Benefits navigation, not Amex merchant-offer interaction.

Post the existing bounded Rewards-to-View-all message with timeout readiness. The per-card merger must treat its Rewards tracker sections as unread, and grant only LISTED coverage after a qualified View all response. Unread or mismatched pages preserve existing progress rather than fabricate empty tracker coverage. Reuse the current bridge schema and storage; add no timer, timeout increase, preference or issuer endpoint.

## Verification

Run failing pure per-card coverage cases and a real WebView switch/list regression before the fix. Include disabled-second-page and wrong-card controls. Then verify the affected bridge, per-card merger and stored-section preservation paths. The current installed APK and its full qualification remain prior-source evidence; a changed app needs fresh qualification before installation. Keep BG-5 source acceptance open until the actual changed card is authoritatively read and applied.

## Construction Limit

construction-debt: one existing-deadline navigation fallback and a section-coverage union. No new protocol field, enrollment path, credential authority, scheduler or signed-plan edit.


## Focused Results

The original intermediate-frame reproduction fails before the Offers correction. After both corrections, all 52 selected unit cases, all 20 selected emulator cases and lint pass. All four Offers update cases and both new Amex fallback cases are included. The original focused aggregate receipt remains FAIL because updates to three handbook files changed the whole-input fingerprint during execution. Preserve that receipt and its passing case outputs without converting it to PASS. A separate full current-candidate qualification runs every required local and emulator check, coverage, Search, security and report reconciliation. No current-source phone installation or acceptance is claimed.

Evidence: reports/offers-dashboard-followup-20261127/amex-offers-stability-green/result.json; reports/offers-dashboard-followup-20261127/amex-offers-stability-current-complete-qualification/running.json.
