# Notification Icon Correction

## Request

The owner reported a plain white status-bar shape and approved the recommendation to use a recognizable monochrome MileStone mark. The original shared drawable was a solid milestone post.

## Change

Replace app/src/main/res/drawable/ic_notification.xml with a 24 dp stone-and-airplane vector. Clipping and transparent separation retain visible detail under Android notification tinting. The four existing notification-builder references continue to use this single resource. The launcher icon, notification text, channels and business logic are unchanged.

## Verification

Gradle lintDebug and assembleDebug pass through the wrapper with two workers and in-process Kotlin compilation. The compiled APK contains the replacement vector. Small-size previews are inspected at 24, 32, 64 and 128 pixels on light and dark backgrounds. A verification-only Java fixture and exact original vector under ignored reports/ are added to a temporary AndroidTest build; no fixture is present in the shipped app APK. Two focused native cases pass on verified emulator-5554: the original drawable is posted as a control, then the production Notifications.refreshing builder posts the new shared resource. Actual before/after status-bar and notification-shade screenshots are inspected and show the solid post replaced by the stone-and-airplane mark. Compiled production class bytes match the earlier qualified candidate exactly. The current resource-only source fingerprint is recorded separately; earlier whole-suite and hosted receipts remain bound to their original source/artifacts and are not relabeled as fresh validation of the icon change.

Evidence: reports/notification-icon-followup-20261201/build.json, native-render-v3/verification.json, visual-review.json, native-render-v3/before-status.png, native-render-v3/after-status.png, native-render-v3/before-shade.png and native-render-v3/after-shade.png. The first PowerShell argument split, unsuccessful shell previews and missing Kotlin fixture attempt are retained; the passing Java fixture does not erase them. No new whole-plan deep-pass cycle or permanent regression test is added for this resource correction.

## Delivery

The exact emulator-tested debug APK is installed on the hardware-verified owner phone using adb install -r. Its installed checksum matches; package UID and first-install time are preserved, and the foreground app is unchanged. No phone instrumentation, activity launch, synthetic notification, capture or issuer interaction occurs. Phone notification appearance awaits the next ordinary notification; only emulator rendering is visually observed. Installer evidence is reports/notification-icon-followup-20261201/phone-install.json. The verification-only emulator test package is removed after capture.

## Plan Delta

This is the owner's explicit notification-artwork correction, with no plan authority or native record change. Current required integration validation must include the new resource before merge/release. The native closure-permission repair subsequently accepted the exact owner approval and all 37 inherited gaps were carried to v0.7. The ordered v0.6, v0.7, v0.8 objective remains open; release and current integration checks are not complete.
