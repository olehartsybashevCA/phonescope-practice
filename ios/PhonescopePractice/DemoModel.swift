import SwiftUI

/// One row of the result list.
struct Row: Identifiable {
    let id = UUID()
    var title: String
    var subtitle: String
    var mono = false
    var badge: String?
    var image: UIImage?
    var productId: Int?
}

enum Status: Equatable {
    case idle(String)
    case busy(String)
    case ok(String)
    case failed(String)
}

/// Every button of the main screen: sends its request and honestly shows the result.
@MainActor
final class DemoModel: ObservableObject {
    @Published var rows: [Row] = []
    @Published var status: Status = .idle(L10n.tr("Tap a button to send a request"))
    @Published var empty = false
    @Published var emptyText = L10n.tr("Nothing found")
    @Published var askLogin = false
    @Published var username = "emilys"
    @Published var password = "emilyspass"

    private var lastAction: (() -> Void)?
    var canRetry: Bool {
        if case .failed = status { return lastAction != nil }
        return false
    }

    func retry() { lastAction?() }

    // MARK: Actions

    func products() {
        run(products, "GET", "\(API.json)/products?limit=20&select=title,description,price,stock") { r in
            try self.showProducts(r.json()["products"])
            Analytics.track("product_list_viewed", ["count": self.rows.count])
        }
    }

    func search() {
        run(search, "GET", "\(API.json)/products/search?q=phone&select=title,description,price,stock") { r in
            try self.showProducts(r.json()["products"])
            Analytics.track("Search", ["query": "phone"])  // bug left in on purpose: the plan says "search"
        }
    }

    func profile() {
        guard Network.shared.token != nil else {
            askLogin = true
            return
        }
        run(profile, "GET", "\(API.json)/auth/me") { r in
            let j = try r.json()
            self.showLines("\(j["firstName"] ?? "") \(j["lastName"] ?? "") · \(j["email"] ?? "")", r.pretty)
        }
    }

    func login() {
        let body: [String: Any] = ["username": username, "password": password, "expiresInMins": 5]
        run(login, "POST", "\(API.json)/auth/login", json: body) { r in
            let j = try r.json()
            guard let token = j["accessToken"] as? String else { throw DemoError.unexpected("no accessToken") }
            Network.shared.token = token
            log.info("Logged in as \(String(describing: j["username"] ?? ""), privacy: .public)")
            Analytics.track("login", ["method": "password"])
            self.showLines("Logged in as \(j["firstName"] ?? "") \(j["lastName"] ?? "")", r.pretty)
        }
    }

    func checkout() {
        let body: [String: Any] = [
            "order_id": 1001,
            "card_number": "4111 1111 1111 1111",
            "cvv": "123",
            "api_key": "sk_test_demo_51HxYzDummyKey",
            "items": [["id": 1, "qty": 2]],
        ]
        run(checkout, "POST", "https://\(API.bin)/post", json: body) { r in
            self.showLines("Order sent (secrets should be masked in Phonescope)", r.pretty)
            // bug left in on purpose: a typo in the event name
            Analytics.track("purchse", ["order_id": 1001, "revenue": 29.98, "currency": "USD"])
        }
    }

    func plainHTTP() {
        run(plainHTTP, "GET", "http://\(API.bin)/get?session_id=abc123&lang=en") { r in
            self.showLines("Plain HTTP, no TLS", r.pretty)
        }
    }

    func image() {
        run(image, "GET", "\(API.json)/image/400x200/008080/ffffff?text=Phonescope+Practice") { r in
            let picture = UIImage(data: r.body)
            let size = picture.map { "\(Int($0.size.width * $0.scale))×\(Int($0.size.height * $0.scale))" } ?? "?"
            self.rows = [Row(title: "Image \(size)", subtitle: "\(r.body.count) bytes", image: picture)]
        }
    }

    func status(_ code: Int) {
        run({ self.status(code) }, "GET", "https://\(API.bin)/status/\(code)") { r in
            self.showLines("Status \(code) → \(r.code)", r.pretty)
        }
    }

    func slow() {
        run(slow, "GET", "https://\(API.bin)/delay/5") { r in
            self.showLines("Slow 5s → \(r.code)", r.pretty)
        }
    }

    func burst() {
        lastAction = burst
        status = .busy("Sending 10 requests in parallel…")
        rows = []
        empty = false
        Task {
            await withTaskGroup(of: Row.self) { group in
                for i in 1...10 {
                    let path = "/products/\(i)?select=title,price"
                    group.addTask {
                        do {
                            let r = try await Network.shared.send("GET", API.json + path)
                            return Row(title: path, subtitle: "\(r.code) · \(r.ms) ms")
                        } catch {
                            return Row(title: path, subtitle: Network.explain(error))
                        }
                    }
                }
                for await row in group { rows.append(row) }
            }
            status = .ok("Burst finished")
        }
    }

    /// The screen is ready, the server isn't: GET /v1/orders on a host that doesn't exist. With a stub in
    /// Phonescope it shows the orders, an empty state, long names, unknown statuses and errors.
    func orders() {
        lastAction = orders
        status = .busy("GET \(Orders.url)")
        empty = false
        Task {
            do {
                let r = try await Network.shared.send("GET", Orders.url)
                if r.code >= 400 {
                    status = .failed("Couldn't load your orders (\(r.code)), try again later")
                    rows = []
                    return
                }
                guard let list = try r.json()["orders"] as? [[String: Any]] else { throw DemoError.unexpected("no orders list") }
                rows = list.map { o in
                    let id = o["id"] as? Int ?? 0
                    if o["status"] as? String == "on_the_way" { OrderNotification.onTheWay(id) }
                    let total = String(format: "%.2f", (o["total"] as? NSNumber)?.doubleValue ?? 0)
                    let eta = o["eta"] as? String ?? ""
                    return Row(title: "#\(id) · \(Orders.status(o["status"] as? String ?? "?")) · $\(total)",
                               subtitle: "\(o["title"] ?? "") · \(o["items"] ?? 0) items" + (eta.isEmpty ? "" : " · \(eta)"))
                }
                empty = rows.isEmpty
                emptyText = "No orders yet. Your first order will show up here"
                status = .ok("\(r.code) · \(r.ms) ms · \(rows.count) orders")
                Analytics.track("orders_viewed", ["count": rows.count])
            } catch let error as URLError where error.code == .cannotFindHost {
                status = .failed("The orders server isn't ready yet. Add a stub for api.demo-shop.test in Phonescope")
                showLines("No backend", "GET \(Orders.url)\n\nThe host doesn't exist. Phonescope → Stubs → Import → "
                          + "stubs/orders.json from github.com/olehartsybashevCA/phonescope-practice, or create a stub for this address.")
            } catch {
                status = .failed(Network.explain(error))
            }
        }
    }

    func addToCart(_ row: Row) {
        guard let id = row.productId else { return }
        // bug left in on purpose: the plan requires price and currency
        Analytics.track("add_to_cart", ["product_id": id])
        status = .ok("Added to cart: \(row.title)")
    }

    /// Deep links: phonescope-practice://orders opens the orders, phonescope-practice://product/5 a product.
    func open(_ url: URL) {
        guard url.scheme == "phonescope-practice" else { return }
        Analytics.track("deeplink_opened", ["url": url.absoluteString])  // not in the tracking plan
        switch url.host {
        case "orders":
            orders()
        case "product":
            let id = url.pathComponents.dropFirst().first.map { $0.filter(\.isNumber) } ?? ""
            guard !id.isEmpty else { return }
            run({ self.open(url) }, "GET", "\(API.json)/products/\(id)?select=title,description,price,stock") { r in
                try self.showProducts([try r.json()])
            }
        default:
            status = .failed("Unknown link: \(url.absoluteString)")
        }
    }

    func logError() {
        log.warning("Something looks odd: cart total is negative")
        log.error("Failed to parse response: Expected BEGIN_OBJECT but was STRING")
        NSLog("PhonescopePractice: failed to parse response (NSLog copy for older log readers)")
        status = .ok("Wrote a warning and an error to the log (process PhonescopePractice)")
    }

    func crash() {
        log.fault("Demo crash: button pressed on purpose")
        fatalError("Demo crash: button pressed on purpose")
    }

    // MARK: Network

    private func run(_ again: @escaping () -> Void, _ method: String, _ url: String, json: [String: Any]? = nil,
                     ok: @escaping (Response) throws -> Void) {
        lastAction = again
        status = .busy("\(method) \(url)")
        empty = false
        Task {
            do {
                let r = try await Network.shared.send(method, url, json: json)
                if r.code == 401 {
                    status = .failed("Session expired (401)")
                    askLogin = true
                } else if r.code >= 400 {
                    status = .failed("Server error \(r.code), try again later")
                    showLines("Response \(r.code)", r.pretty)
                } else {
                    do {
                        try ok(r)
                        status = .ok("\(r.code) · \(r.ms) ms · \(r.body.count) bytes")
                    } catch {
                        log.error("Bad response from \(url, privacy: .public): \(error.localizedDescription, privacy: .public)")
                        status = .failed("Unexpected response: \(error.localizedDescription)")
                    }
                }
            } catch {
                status = .failed(Network.explain(error))
            }
        }
    }

    // MARK: Screen states

    private func showProducts(_ raw: Any?) throws {
        guard let list = raw as? [[String: Any]] else { throw DemoError.unexpected("no products list") }
        rows = list.map { p in
            // A stub or an "Empty response" check can set stock to 0: the screen must say so
            let stock = p["stock"] as? Int
            return Row(title: "\(p["title"] ?? "?") · $\(p["price"] ?? "?")",
                       subtitle: "\(p["description"] ?? "")",
                       badge: stock == 0 ? "Out of stock" : nil,
                       productId: p["id"] as? Int)
        }
        empty = rows.isEmpty
        emptyText = L10n.tr("Nothing found")
    }

    private func showLines(_ head: String, _ text: String) {
        rows = [Row(title: head, subtitle: text.isEmpty ? "(empty body)" : text, mono: true)]
        empty = false
    }
}
