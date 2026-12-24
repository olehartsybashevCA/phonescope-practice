# Wiresay Practice for iPhone

A dummy app for testing Wiresay on iPhone: the twin of [`android/`](../android) for Android, with the same
buttons. SwiftUI, iOS 17+, no dependencies. Data comes from dummyjson.com and httpbin.org, and from the app's
own GraphQL server.

```bash
ios/build.sh                          # build, install and launch on the booted simulator
TEAM=<team id> ios/build.sh --device  # the same on the iPhone on the cable
ios/build.sh -- -action products      # launch and press a button right away
```

For the iPhone, Xcode must know your Apple account (Xcode → Settings → Accounts) so it can sign the app with
automatic signing. Or open `PhonescopePractice.xcodeproj`, pick your team under Signing & Capabilities and press Run.
On the iPhone, Developer Mode must be on.

The app sends its requests with URLSession, so Wiresay sees them through the Wi-Fi proxy once the certificate
is trusted. Plain HTTP is allowed on purpose (App Transport Security is off). The log is written with `Logger`
(subsystem `app.phonescope.practice`) and shows up in the Logs tab for the process **WiresayPractice**.

| Button | What it sends | What to check |
| --- | --- | --- |
| Products, Search | GET with a product list | "Empty response", "Long text", "Lots of data"; a stub with `"stock": 0` shows "Out of stock" |
| Login | POST with a password, JWT in the response | Password and token are hidden |
| Profile | GET with `Authorization: Bearer` | "Session expired": the login dialog opens again |
| Checkout | POST with a card number, CVV, `api_key` | Masking |
| HTTP (plain) | http without TLS, `session_id` in the URL | Visible without a certificate |
| Image | PNG | Binary response |
| Error 500, Slow 5s | An error and a 5 s delay | Error text, "Retry", indicator |
| Burst ×10 | 10 parallel requests | The list does not get mixed up |
| Log error, Crash | A warning and an error in the log, a crash | Logs tab, crash reports |
| Card (leak) | A screen that is never freed: +4 MB on every open and back | "Memory leak check" says it looks like a leak |
| Card (no leak) | The same screen, fixed: it unsubscribes when closed | "Memory leak check" says no leak |
| Where am I | Location on a map, with the address and speed | A place or a route set on the Location tab |
| GraphQL orders, profile, buy | POST to one GraphQL address | Errors inside a 200 answer, a partial response: see [GraphQL](../android/README.md#graphql) |

With no network, on a timeout and on a certificate error, the app shows a clear message and a "Retry" button.

`-action` takes `products`, `search`, `login`, `checkout`, `http`, `image`, `error500`, `slow`, `burst`, `log`,
`card-leak`, `card`, `location`, `gql-orders`, `gql-profile` or `gql-buy`: handy for recording videos.

## The same extras as on Android

My orders (a screen without a backend, for stubs), the GraphQL buttons with their bugs, Mixpanel analytics with bugs to find against a tracking plan,
Russian and German translations, deep links (`wiresay-practice://orders`, `wiresay-practice://product/5`; the former `phonescope-practice://` too),
an order notification, and the dark mode and large font bugs work the same way as in the Android app: see
[`android/README.md`](../android/README.md). The stubs file and the tracking plan are shared:
`stubs/orders.json`, `stubs/graphql.json` and `analytics/tracking-plan.csv`. `-action orders` opens the orders at
launch. On an iPhone, Wiresay switches the app's language; dark mode, font size, deep links and notifications
work in the simulator.
