# Wiresay Practice

A dummy app for testing Wiresay on Android. No Gradle: `build.sh` calls the Android SDK tools directly.

```bash
android/build.sh            # build/phonescope-practice.apk
android/build.sh --install  # build, install on the phone via adb and launch
```

It trusts user certificates and allows http, so the proxy sees all traffic. Data comes
from dummyjson.com and httpbin.org, and from the app's own GraphQL server.

| Button | What it sends | What to check |
| --- | --- | --- |
| Products, Search | GET with a product list | "Empty response", "Long text", "Lots of data" |
| Login | POST with a password, JWT in the response | Password and token are hidden |
| Profile | GET with `Authorization: Bearer` | "Session expired": the login screen opens, no data is lost |
| Checkout | POST with a card number, CVV, `api_key` | Masking |
| HTTP (plain) | http without TLS, `session_id` in the URL | Visible without a certificate |
| Image | PNG | Binary response |
| Error 500, Slow 5s | An error and a 5 s delay | Error text, "Retry", indicator |
| Burst ×10 | 10 parallel requests | The list does not get mixed up |
| Log error, Crash | An error in logcat, a crash | Log |
| Card (leak) | A screen that is never freed: +4 MB on every open and back | "Memory leak check" says it looks like a leak |
| Card (no leak) | The same screen, fixed: it unsubscribes when closed | "Memory leak check" says no leak |
| My orders | GET `https://api.demo-shop.test/v1/orders`, a backend that doesn't exist | Stubs: the screen works before the server does |
| GraphQL orders, profile, buy | POST to one GraphQL address, see [GraphQL](#graphql) | Errors inside a 200 answer, a partial response |
| Long list | 500 rows that are slow to draw | Phone → smoothness: dropped frames while scrolling |
| Slow start | Turns on 1.5 s of work before the first frame (restart the app) | Phone → launch time |

With no network, on a timeout and on a certificate error, the app shows a clear message and a "Retry" button.

A button can be pressed at launch, which is handy for recording videos, with the same names as the iPhone app's
`-action`: `adb shell am start -n app.phonescope.practice/.MainActivity -e action products` (`products`, `search`,
`login`, `checkout`, `http`, `image`, `error500`, `slow`, `burst`, `log`, `card-leak`, `card`, `orders`, `long-list`).
A product with `"stock": 0` from a stub or a check is marked "Out of stock".

## My orders: a screen without a backend

The orders screen is written, the server isn't: `api.demo-shop.test` never resolves (`.test` is a reserved domain).
Without a stub the app says the orders server isn't ready yet. With one, Wiresay answers in its place.

In Wiresay: **Stubs → Import** and pick `stubs/orders.json`. It has one stub with seven variants;
switch between them while you tap **My orders** again:

| Variant | What the screen shows |
| --- | --- |
| Three orders | On the way, delivered, cancelled |
| No orders | The empty state |
| Very long name | A 120-character product name |
| Unknown status | `awaiting_pickup`, a status the app doesn't know |
| 100 orders | A long list |
| Slow server, 4 s | The loading indicator |
| Server error 500 | The error message and **Retry** |

Two bugs are left in on purpose, for a tester to find with these stubs: "1 items" instead of "1 item", and an
unknown status shown as the raw `awaiting_pickup`.

## GraphQL

Three buttons talk to the app's own GraphQL server, `https://practice.wiresay.com/graphql` (its code is in
[`server/`](../server)). Every request is a POST to that one address: what is asked is in the body. Wiresay
reads the operation out of it, so the three requests have their own names and their own checks and stubs.
This needs Wiresay, or Phonescope newer than 0.1.4.

| Button | Operation | What to check |
| --- | --- | --- |
| GraphQL orders | `query GetOrders`: orders and recommendations | "Server is broken", "Partial response", "Empty response", "Lots of data" |
| GraphQL profile | `query GetProfile` | "Session expired": the login dialog opens |
| GraphQL buy | `mutation PlaceOrder` with a product, a quantity and a promo code | The warning on the request in Wiresay; "Edit and send" |

A GraphQL server reports a failure inside an answer with code 200, in `errors`. The profile reads it, as every
screen should. The other two don't, and four bugs are left in on purpose:

- **GraphQL orders + "Server is broken":** the app says "No orders yet" instead of an error.
- **GraphQL orders + "Partial response":** the recommendations come back as `null` with an error next to them, and
  the app shows "Unexpected response" instead of the orders that did arrive. The schema allows `null` there.
- **GraphQL buy** sends the quantity as text (`"2"`) where the schema wants a number. The server refuses it, and
  Wiresay marks the request: "Error inside the response".
- **GraphQL buy** says "Order placed" anyway. To prove the server is fine, use **Edit and send**, change
  `"quantity": "2"` to `"quantity": 2` in the variables and send: the order comes back.

`stubs/graphql.json` has stubs for `GetOrders` and `GetProfile`, each with several variants. They are switched off
in the file, so importing them doesn't replace the server until you turn one on. `-e action` also takes
`gql-orders`, `gql-profile` and `gql-buy`.

## Analytics

Every action sends a Mixpanel event to `api.mixpanel.com/track` with a made-up project token, so Mixpanel
drops them, but Wiresay's **Analytics** tab reads them. Load the tracking plan
`analytics/tracking-plan.csv` there.

| Action | Event |
| --- | --- |
| Start | `app_open`, `screen_view` |
| Products | `product_list_viewed` |
| Search | `Search` |
| Login | `login` |
| Tap a product in the list | `add_to_cart` |
| Checkout | `purchse` |
| My orders | `orders_viewed` |
| A deep link | `deeplink_opened` |

Bugs left in on purpose, and what Wiresay shows for them:

- `Search` instead of `search`: marked as a likely typo.
- `add_to_cart` without `price` and `currency`: missing parameters.
- `purchse` instead of `purchase`: an event that isn't in the plan, and `purchase` never seen.
- `screen_view` fires twice on start: counted twice.
- `deeplink_opened` isn't in the plan; `share_product` is in the plan but the app has no such button.

## The Phone tab

- **Dark mode:** the screen follows it, but list titles stay black and disappear on the dark background.
- **Large font:** buttons have a fixed height, so their text gets clipped.
- **App language:** Russian and German translations; "My orders" is left in English in Russian, and the long
  German words don't fit the buttons. Arabic and Hebrew mirror the layout (`supportsRtl`).
- **Deep links:** `wiresay-practice://orders` opens the orders, `wiresay-practice://product/5` a product. The former `phonescope-practice://` links work too.
- **Permissions:** on Android 13+ the app asks to send notifications on first start; resetting permissions asks
  again. With the permission, an order "On the way" shows a notification.
