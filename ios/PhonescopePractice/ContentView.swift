import SwiftUI

@main
struct PhonescopePracticeApp: App {
    init() {
        log.info("Started, iOS \(UIDevice.current.systemVersion, privacy: .public)")
        OrderNotification.ask()
        Analytics.track("app_open")
        Analytics.track("screen_view", ["screen": "home"])
    }

    var body: some Scene {
        WindowGroup { ContentView() }
    }
}

enum Screen: Hashable {
    case card(leak: Bool)
    case location
}

struct ContentView: View {
    @StateObject private var model = DemoModel()
    @State private var path: [Screen] = []

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8), count: 3)

    var body: some View {
        NavigationStack(path: $path) {
            List {
                Section {
                    LazyVGrid(columns: columns, spacing: 8) {
                        button("Products", model.products)
                        button("Search", model.search)
                        button("Login") { model.askLogin = true }
                        button("Profile", model.profile)
                        button("Checkout", model.checkout)
                        button("HTTP (plain)", model.plainHTTP)
                        button("Image", model.image)
                        button("Error 500") { model.status(500) }
                        button("Slow 5s", model.slow)
                        button("Burst ×10", model.burst)
                        button("Log error", model.logError)
                        button("Crash", model.crash)
                        button("Card (leak)") { path.append(.card(leak: true)) }
                        button("Card (no leak)") { path.append(.card(leak: false)) }
                        button("Where am I") { path.append(.location) }
                        button("My orders", model.orders)
                        button("GraphQL orders", model.gqlOrders)
                        button("GraphQL profile", model.gqlProfile)
                        button("GraphQL buy", model.gqlBuy)
                    }
                    .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
                    StatusBar(status: model.status, canRetry: model.canRetry, retry: model.retry)
                }
                Section {
                    if model.empty {
                        Text(model.emptyText).foregroundStyle(.secondary).frame(maxWidth: .infinity)
                    }
                    ForEach(model.rows) { row in
                        RowView(row: row).contentShape(Rectangle()).onTapGesture { model.addToCart(row) }
                    }
                }
            }
            .navigationTitle("Phonescope Practice")
            .navigationDestination(for: Screen.self) { screen in
                switch screen {
                case .card(let leak): CardView(leak: leak)
                case .location: LocationView()
                }
            }
            .task { autorun() }
            // bug left in on purpose: on start this fires right after the one in init
            .onAppear { Analytics.track("screen_view", ["screen": "home"]) }
            .onOpenURL { model.open($0) }
            .alert(Network.shared.token == nil ? "Log in" : "Session expired, log in again", isPresented: $model.askLogin) {
                TextField("username", text: $model.username)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                SecureField("password", text: $model.password)
                Button("Log in", action: model.login)
                Button("Cancel", role: .cancel) {}
            }
        }
    }

    /// `-action <name>` at launch presses a button: for checks and for recording videos without tapping
    private func autorun() {
        let args = ProcessInfo.processInfo.arguments
        guard let i = args.firstIndex(of: "-action"), i + 1 < args.count else { return }
        switch args[i + 1] {
        case "products": model.products()
        case "search": model.search()
        case "login": model.login()
        case "checkout": model.checkout()
        case "http": model.plainHTTP()
        case "image": model.image()
        case "error500": model.status(500)
        case "slow": model.slow()
        case "burst": model.burst()
        case "log": model.logError()
        case "card-leak": path.append(.card(leak: true))
        case "card": path.append(.card(leak: false))
        case "location": path.append(.location)
        case "orders": model.orders()
        case "gql-orders": model.gqlOrders()
        case "gql-profile": model.gqlProfile()
        case "gql-buy": model.gqlBuy()
        default: log.error("Unknown -action \(args[i + 1], privacy: .public)")
        }
    }

    private func button(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(L10n.tr(title))
                .font(.footnote.weight(.medium))
                .lineLimit(2)
                // bug left in on purpose: a fixed height clips the text with a large font
                .frame(maxWidth: .infinity, minHeight: 34, maxHeight: 34)
        }
        .buttonStyle(.bordered)
    }
}

struct StatusBar: View {
    let status: Status
    let canRetry: Bool
    let retry: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            if case .busy = status { ProgressView() }
            Text(text).font(.footnote).foregroundStyle(color).lineLimit(3)
            Spacer(minLength: 0)
            if canRetry { Button(L10n.tr("Retry"), action: retry).buttonStyle(.borderedProminent) }
        }
    }

    private var text: String {
        switch status {
        case .idle(let s), .busy(let s), .ok(let s), .failed(let s): return s
        }
    }

    private var color: Color {
        switch status {
        case .idle, .busy: return .secondary
        case .ok: return .green
        case .failed: return .red
        }
    }
}

struct RowView: View {
    let row: Row

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline) {
                // bug left in on purpose: black stays black, invisible on the dark background in dark mode
                Text(row.title).font(.headline).foregroundStyle(.black).lineLimit(2)
                if let badge = row.badge {
                    Text(badge)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 6).padding(.vertical, 2)
                        .background(.red.opacity(0.15), in: Capsule())
                        .foregroundStyle(.red)
                }
            }
            if row.mono {
                Text(row.subtitle).font(.system(.caption, design: .monospaced)).textSelection(.enabled)
            } else {
                Text(row.subtitle).font(.subheadline).foregroundStyle(.secondary).lineLimit(3)
            }
            if let image = row.image {
                Image(uiImage: image).resizable().scaledToFit()
            }
        }
        .padding(.vertical, 2)
    }
}
