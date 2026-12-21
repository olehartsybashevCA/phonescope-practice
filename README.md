# Phonescope Practice

An app to practice mobile testing with [Phonescope](https://phonescope.app): it sends real requests, and it has
bugs left in on purpose for you to find. The same app for Android and iPhone.

**Install it:** [Android APK](https://phonescope.app/get/practice-android) ·
[iPhone via TestFlight](https://testflight.apple.com/join/UtzxdZ1h) · tasks with hints and answers:
[phonescope.app/learn/practice-app](https://phonescope.app/learn/practice-app)

| Folder | Contents |
| --- | --- |
| [`android/`](android) | The Android app: `android/build.sh --install` builds it and installs it on the phone or emulator |
| [`ios/`](ios) | The iPhone app: `ios/build.sh` for the simulator, `TEAM=<team id> ios/build.sh --device` for an iPhone |
| [`stubs/`](stubs) | Stubs to import into Phonescope (**Stubs → Import**): answers for a server that doesn't exist yet, and for GraphQL operations |
| [`server/`](server) | The app's GraphQL server at `practice.phonescope.app/graphql`, a Cloudflare Worker: `npm install && npm test` |
| [`analytics/`](analytics) | The tracking plan to load on Phonescope's **Analytics** tab |

What each button sends and what to check is in [`android/README.md`](android/README.md); the iPhone app has the
same buttons ([`ios/README.md`](ios/README.md)).

The app talks to the public test services dummyjson.com and httpbin.org, and to its own small GraphQL server. Analytics events go to Mixpanel with a
made-up project token, so Mixpanel drops them; Phonescope reads them on the way.

Some of the bugs to find: analytics events with a typo, a missing parameter and a duplicate; list titles that
disappear in dark mode; buttons that clip their text with a large font; a label left untranslated; an order status
the app doesn't know; GraphQL errors the app never reads. The READMEs list all of them, so read them after you have looked.

MIT license: use it in your courses and materials freely, see [`LICENSE`](LICENSE).
