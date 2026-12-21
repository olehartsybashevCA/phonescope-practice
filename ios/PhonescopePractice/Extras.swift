import Foundation
import UserNotifications

// The same extras as the Android app (android/): analytics with bugs to find against a tracking plan,
// translations with one label left in English, and an order notification. See README.

/// The orders backend is not written yet: the .test domain never resolves, so only a Phonescope stub answers.
enum Orders {
    static let url = "https://api.demo-shop.test/v1/orders"

    /// GraphQL writes statuses in capitals (ON_THE_WAY), the REST stub in small letters.
    static func status(_ raw: String) -> String {
        switch raw.lowercased() {
        case "new": return "New"
        case "on_the_way": return "On the way"
        case "delivered": return "Delivered"
        case "cancelled": return "Cancelled"
        default: return raw  // an unknown status is shown as is
        }
    }

    /// One order as a list row. The id is a number in the REST stub and text in GraphQL.
    static func row(_ o: [String: Any]) -> Row {
        let id = (o["id"] as? Int).map(String.init) ?? (o["id"] as? String ?? "0")
        let total = String(format: "%.2f", (o["total"] as? NSNumber)?.doubleValue ?? 0)
        let eta = o["eta"] as? String ?? ""
        return Row(title: "#\(id) · \(status(o["status"] as? String ?? "?")) · $\(total)",
                   subtitle: "\(o["title"] ?? "") · \(o["items"] ?? 0) items" + (eta.isEmpty ? "" : " · \(eta)"))
    }
}

/// The app's own GraphQL server (the server/ folder of the repository). One address for every request:
/// what is asked is in the body, not in the URL.
enum GraphQL {
    static let url = "https://practice.phonescope.app/graphql"
    static let orders = """
        query GetOrders($first: Int!) {
          orders(first: $first) { id title status total items eta }
          recommendations { id title price }
        }
        """
    static let profile = """
        query GetProfile {
          me { id name email loyaltyPoints }
        }
        """
    static let placeOrder = """
        mutation PlaceOrder($input: PlaceOrderInput!) {
          placeOrder(input: $input) {
            order { id title status total }
            pointsEarned
          }
        }
        """
}

/// Mixpanel events with a made-up project token: Mixpanel drops them, Phonescope's Analytics tab reads them.
enum Analytics {
    private static let deviceId: String = {
        if let id = UserDefaults.standard.string(forKey: "device_id") { return id }
        let id = UUID().uuidString
        UserDefaults.standard.set(id, forKey: "device_id")
        return id
    }()

    static func track(_ event: String, _ props: [String: Any] = [:]) {
        var all: [String: Any] = [
            "token": "demo-project-token",
            "distinct_id": deviceId,
            "time": Int(Date().timeIntervalSince1970 * 1000),
            "$os": "iOS",
            "app_version": "1.1",
        ]
        all.merge(props) { _, new in new }
        guard let json = try? JSONSerialization.data(withJSONObject: [["event": event, "properties": all]]) else { return }
        let data = json.base64EncodedString()
            .addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        var request = URLRequest(url: URL(string: "https://api.mixpanel.com/track")!)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data("data=\(data)".utf8)
        URLSession.shared.dataTask(with: request) { _, _, error in
            if let error { log.warning("Analytics event \(event, privacy: .public) not sent: \(error.localizedDescription, privacy: .public)") }
        }.resume()
    }
}

/// Translations for Phonescope's app language check. "My orders" is left untranslated in Russian on purpose.
enum L10n {
    private static let ru: [String: String] = [
        "Products": "Товары", "Search": "Поиск", "Login": "Вход", "Profile": "Профиль", "Checkout": "Оплата",
        "Image": "Картинка", "Error 500": "Ошибка 500", "Slow 5s": "Медленно 5 с", "Burst ×10": "Пачка ×10",
        "Log error": "Ошибка в лог", "Crash": "Падение", "Card (leak)": "Карточка (утечка)",
        "Card (no leak)": "Карточка (без утечки)", "Where am I": "Где я",
        "Tap a button to send a request": "Нажмите кнопку, чтобы отправить запрос",
        "Nothing found": "Ничего не найдено", "Retry": "Повторить",
        "GraphQL orders": "GraphQL: заказы", "GraphQL profile": "GraphQL: профиль", "GraphQL buy": "GraphQL: покупка",
    ]
    private static let de: [String: String] = [
        "Products": "Produkte", "Search": "Suche", "Login": "Anmelden", "Profile": "Profil", "Checkout": "Bezahlen",
        "Image": "Bild", "Error 500": "Fehler 500", "Slow 5s": "Langsam 5 s", "Burst ×10": "Serie ×10",
        "Log error": "Fehler protokollieren", "Crash": "Absturz", "Card (leak)": "Karte (Speicherleck)",
        "Card (no leak)": "Karte (ohne Speicherleck)", "My orders": "Meine Bestellungen", "Where am I": "Wo bin ich",
        "Tap a button to send a request": "Tippe auf eine Schaltfläche, um eine Anfrage zu senden",
        "Nothing found": "Nichts gefunden", "Retry": "Wiederholen",
        "GraphQL orders": "GraphQL: Bestellungen", "GraphQL profile": "GraphQL: Profil", "GraphQL buy": "GraphQL: Kauf",
    ]

    /// The language the app runs in: Phonescope sets it with -AppleLanguages, Info.plist lists the supported ones.
    static func tr(_ en: String) -> String {
        let lang = String((Bundle.main.preferredLocalizations.first ?? "en").prefix(2))
        return (lang == "ru" ? ru : lang == "de" ? de : [:])[en] ?? en
    }
}

/// A local notification when an order is on the way, once per launch.
enum OrderNotification {
    private static var sent = false

    static func ask() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
    }

    static func onTheWay(_ id: Int) {
        guard !sent else { return }
        sent = true
        let content = UNMutableNotificationContent()
        content.title = "Order #\(id) is on the way"
        content.body = "The courier will arrive today"
        let request = UNNotificationRequest(identifier: "order-\(id)", content: content,
                                            trigger: UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false))
        UNUserNotificationCenter.current().add(request)
    }
}
