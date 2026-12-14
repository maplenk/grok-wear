# Plan: Grok Wear on Google Play

**Status:** a plan, open for comments. Nothing has been submitted to Google Play, and nothing here changes the app yet.

Grok Wear is installed today from GitHub releases over Wi-Fi debugging ([INSTALL.md](INSTALL.md)). The maintainer's Google Play developer account is now live. This plan covers what Play asks of this app, the decisions that come first, and the work, in order.

The rules below were read from Google's Play Console Help and Android Developers pages in December 2026 (see [Sources](#sources)). Play changes them often, so check each one again before acting on it.

## 1. Decisions before anything is submitted

The biggest risks are about policy, not code, and they fall on the developer account. A rejected app can be fixed and sent again. Repeated or serious policy violations can get the whole account suspended.

1. **The name.** Play's Impersonation policy doesn't allow titles or icons that suggest a link with another company that doesn't exist. Its Intellectual Property policy asks for written permission, sent to Play before submission, to use a third party's brand name. "Grok" is xAI's name. The icon is already our own (the Split icon, no xAI marks).
   - We need either xAI's written permission, or a name that doesn't lead with "Grok".
   - The listing would still say plainly what the app works with, and that it's unofficial.
2. **Grok's private API.** Play's Device and Network Abuse policy names "apps that access or use a service or API in a manner that violates its terms of service" as a violation. Grok Wear uses the same private endpoints as Grok's own apps. xAI's terms need reading for this. Asking xAI is the cleanest answer.
3. **Account type.** A personal account created after 13 November 2023 can't publish to Production until it has run a closed test with at least 12 testers opted in for 14 days in a row. Organization accounts don't have this rule.
4. **The signing key.** Play signs the app it delivers (Play App Signing).
   - **Recommended:** give Play our existing release key, using Google's PEPK tool. Play and GitHub builds then have the same signature, so either can update the other and people can switch without losing their sign-in.
   - **The alternative:** let Google generate a new key. Then a Play install and a GitHub install can't update each other.
   - The key choice can only be changed before the first open-testing or Production release.
   - Either way, Play builds are uploaded with a separate upload key. It's kept with the release key, never in GitHub or CI.
5. **How Google's reviewers get in.** Before Play publishes an app, Google's reviewers install it and check it. Grok Wear does nothing without a Grok sign-in, so Play requires us to give them sign-in details in Play Console. Play's rules for those details:
   - They must work at all times, be reusable, and work from any country.
   - If sign-in normally needs a one-time code or 2-step verification, we give reviewers credentials that skip it.
   - For apps that sign in through another service, we still supply the account, with step-by-step instructions.
   - Play's page doesn't offer reviewers signing up themselves, a demo mode, or a video as a substitute. It does accept a ready-made demo account.

   So we need **a Grok account made only for Google's reviewers**: nothing private in it, and a sign-in that needs no code. The instructions would be: install Grok on a phone, sign in with this account, open Grok Wear on the watch, and scan its QR code. Play asks for a static URL when the sign-in details themselves are a QR code; ours is made fresh on the watch each time, so written steps fit instead.

   Demo mode (`ui_preview`, debug builds only) stays useful for store screenshots, but it isn't a way in for reviewers.
6. **The package name** stays `si.zya.grokwear`. It can't change on Play once published, and keeping it lets GitHub installs update to Play builds, and back, when the key is shared.

## 2. What Play asks of a Wear OS app

**Builds**
- An Android App Bundle (AAB), not an APK, for a first Wear OS release.
- Target API 35 or higher for Wear OS apps. We target 36.
- Declared as a watch app (`android.hardware.type.watch`) that runs without a phone (`com.google.android.wearable.standalone`). Both are already in the manifest.

**Store listing**
- A title (up to 30 characters), a short description (up to 80) and a full description (up to 4,000).
- A 512 × 512 icon and a 1024 × 500 feature graphic.
- At least one Wear OS screenshot: 1:1, the app's screen only, with no device frame, mask or added text. Demo mode gives synthetic Bots and chats, so no real account shows.
- A privacy policy URL. [PRIVACY.md](../PRIVACY.md) is a starting point.

**App content forms**
- Data safety, sign-in details for reviewers (see decision 5), ads (none), content rating and target audience.
- **Foreground service declarations,** each with a short video of a person starting the feature:
  - `microphone|mediaPlayback` (`VoiceService`): a call, started by the user.
  - `dataSync` (`ReplyAlertService`): waits up to ten minutes for a Bot's reply after you send a message. It's started by the user, but whether it fits one of Play's accepted `dataSync` uses needs checking. If not, it may need another type or a user-initiated data transfer job.

**Updates**
- Play's Device and Network Abuse policy: an app distributed via Google Play "may not modify, replace, or update itself using any method other than Google Play's update mechanism".
- Grok Wear never installs anything itself (it has no `REQUEST_INSTALL_PACKAGES`). But its daily GitHub check shows an update notice that links to a GitHub release.
- When installed from Play, the app should leave updates to Play and not run that check. The installer can be read with `PackageManager.getInstallSourceInfo` (API 30+, our minimum).

## 3. The work, in order

1. **Decisions** from section 1. Nothing goes to Play until the name and the API question are settled.
2. **Build changes,** each its own PR:
   - **An app bundle.** `bundleRelease`, signed with the upload key, from a new `release.sh play` step. The GitHub APK flow stays as it is.
   - **No GitHub update check on Play installs**, and its Settings switch hidden there.
   - **The new name,** if decision 1 changes it: `app_name`, the Tile, the complication, and the README.
3. **Listing assets** in `docs/play/`: the listing text, screenshots from demo mode, the feature graphic, and draft answers for data safety and the foreground-service forms, all reviewed in a PR before they go into Play Console.
4. **Play Console setup,** done by the maintainer: create the app, set up Play App Signing, fill in the forms (including the reviewer account's sign-in details), and upload the AAB to internal testing first.
5. **Closed test** (personal account only): 12 or more testers with Wear OS watches and Grok accounts, opted in for 14 days in a row, then the request for Production.
6. **Production.** After that, each release goes to GitHub and Play with the same version code, built from the same commit.

## 4. Open questions

- Will xAI give permission for the name, or comment on the API question?
- Which name, if not Grok Wear?
- Where do 12 closed testers come from? Each needs a Wear OS watch and a Grok account.
- Should the store listing be translated, now that most of the app's text is in `strings.xml` (#3)?
- Does `ReplyAlertService` fit a Play `dataSync` use case, or does it need another approach?
- Can a Grok account sign in with just an email and password, with no emailed code? If not, how would reviewers get past the code?
- Does Grok Bot need a paid Grok plan? If so, the reviewer account needs one too.

## Sources

- [App testing requirements for new personal developer accounts](https://support.google.com/googleplay/android-developer/answer/14151465)
- [Target API level requirements for Google Play apps](https://support.google.com/googleplay/android-developer/answer/11926878)
- [Package and distribute Wear OS apps](https://developer.android.com/training/wearables/apps/packaging)
- [Wear OS app quality](https://developer.android.com/docs/quality-guidelines/wear-app-quality)
- [Add preview assets to showcase your app](https://support.google.com/googleplay/android-developer/answer/9866151)
- [Use Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)
- [Prepare your app for review](https://support.google.com/googleplay/android-developer/answer/9859455)
- [Requirements for providing sign in details for review](https://support.google.com/googleplay/android-developer/answer/15748846)
- [Impersonation](https://support.google.com/googleplay/android-developer/answer/9888374)
- [Developer Program Policy](https://support.google.com/googleplay/android-developer/answer/14906471)
- [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/16559646)
- [Foreground service and full-screen intent requirements](https://support.google.com/googleplay/android-developer/answer/13392821)
- [xAI consumer terms of service](https://x.ai/legal/terms-of-service)
