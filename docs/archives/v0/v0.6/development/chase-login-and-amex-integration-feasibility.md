# Chase Login and Amex Integration Feasibility

**Date**: 2026-11-22
**Status**: Owner verified Capture push approval; normal-build live qualification pending

## Owner Correction

The owner reports that MileStone Capture cannot currently sign in to Chase because Chase requests sign-in using its mobile app. Asking for another offer capture before resolving that challenge is not actionable. Mobile-app verification may be a normal production requirement for other users too, so the investigation covers the shared login path rather than only a Capture workaround.

## Chase Findings

[Chase trusted-device guidance](https://www.chase.com/personal/banking/education/basics/trusteddevice) explains that some account access requires a smartphone verified through Chase Mobile. The [Digital Services Agreement](https://www.chase.com/content/dam/legal-agreements/library/en/dsa_la/versions/dsa_la.pdf) also describes mobile-app/trusted-device verification. These sources establish that the requirement is plausible, not the exact flow shown to this account.

The shared LoginBridge accepts allowed HTTPS navigation inside its WebView. Interactive external HTTPS links can be offered to the user; non-HTTPS app links are blocked without being offered. A required app-scheme or intent link would therefore not launch through this handler. No actual Chase link or scheme has been observed, so this is a conditional finding rather than a reproduced Chase defect.

BridgeSession can also navigate once to the dashboard after an interactive timeout on an unrecognized first-party page that reports no input. A waiting-for-app-approval page might match that condition. The current screen and return behavior must be established before changing this behavior, which existing sign-in flows also use.

The critical distinction is whether Chase offers a button that launches its app, asks the user to approve the same pending web login separately, or refuses this web client entirely. The owner has been asked for only the instruction/button text, with no account values. That answer determines the safe reproduction and patch; do not invent an app scheme or broaden arbitrary external intent handling.

## Capture Alternatives

A user-authorized normal browser capture, sanitized before persistence and inspected through the existing structure-only tools, could provide selector evidence if browser sign-in succeeds. It would not establish that MileStone's isolated WebView session can sign in or refresh. It is therefore a limited fallback for evidence, not proof of production login support. Another app's private data and authentication cookies are not a capture interface. No phone access, cookie extraction or browser export was performed during this review.

## Amex Clarification

The existing approved plan requires issuer authorization before enabling automated Amex Offers interaction. The relevant [Amex Offers terms](https://www.americanexpress.com/en-us/benefits/offers/partner-terms/) distinguish issuer-authorized tools from unauthorized automated offer interaction. This is a feasibility and account-policy constraint already recorded by the plan, not a request for the owner's login credentials. The implementer should research supported integrations rather than ask the owner to produce an unspecified permission.

Official [Smart Offer Partnerships documentation](https://a4dexternal.americanexpress.com/products/smart-offer-partnerships-public/overview) describes registered partners' card-linked programs, transaction data and activation APIs, with an executed agreement, security review and production credentials. That description does not establish access to an individual's existing consumer Amex Offers. Similarly named Default Offers and Targeted Offers SDKs describe prospective-card acquisition offers and do not establish merchant-offer enrollment support.

The official developer [integration guide](https://developer.americanexpress.com/documentation/how-it-works) describes access requests and some restricted/unlisted products. No public self-service integration applicable to MileStone's consumer offer-enrollment goal was established by this review. The partner overview was available through official indexed text; a direct developer-portal request returned 403. No access-control bypass, registration, credential request, issuer contact or partner enrollment was attempted. Public documentation does not establish account source admission.

## Next Evidence

First identify the Chase challenge from its instruction/button text, then reproduce its link or waiting behavior with synthetic inputs. Exercise a correction on the assigned emulator before any phone installation or real login verification. A production handoff must preserve the pending WebView and origin/profile boundaries; a successful Chase-app login alone is not proof of the pending WebView login succeeding. If browser capture is needed independently, define its finite scope and privacy handling before collection. Amex automatic enrollment stays blocked under the existing plan while supported-path feasibility remains unproved.

## Owner Verification | Push Approval

The owner supplied a screenshot of the Chase identity-confirmation page with two choices: Confirm using our mobile app, which sends a push notification, and Sign into our mobile app. After choosing the push-confirmation option, approving the initiated sign-in and returning to Capture, the owner confirmed that sign-in worked and reached a selected card's dashboard and Chase Offers list. This is owner-verified Capture evidence, not an automated live test or a new source capture.

AuthWebViewModal and LoginBridge are shared main-source components; the capture build inherits debug and adds capture controls and page retention. The first push-approval route therefore needs no separate app-link implementation in the normal build. This observation does not verify the second mobile-app-sign-in option or make arbitrary external intents safe. The earlier non-HTTPS-link and timeout candidates are not established causes of this successful route. Normal-build live verification remains a later qualification step. No auth patch, host-policy widening, credential access or session migration is needed for the observed push flow. User approval in Chase Mobile remains required when Chase requests it.
