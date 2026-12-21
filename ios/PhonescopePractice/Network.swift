import Foundation
import os

/// The app's log: visible in Phonescope's Logs tab for the "PhonescopePractice" process.
let log = Logger(subsystem: "app.phonescope.practice", category: "PhonescopePractice")

/// Public test services, the same as in the Android demo.
enum API {
    static let json = "https://dummyjson.com"
    static let bin = "httpbin.org"
}

struct Response {
    var code: Int
    var body: Data
    var ms: Int

    var text: String { String(decoding: body, as: UTF8.self) }

    /// JSON pretty-printed when it is JSON, else the text as is.
    var pretty: String {
        guard let object = try? JSONSerialization.jsonObject(with: body),
              let data = try? JSONSerialization.data(withJSONObject: object, options: [.prettyPrinted, .sortedKeys])
        else { return text }
        return String(decoding: data, as: UTF8.self)
    }

    func json() throws -> [String: Any] {
        guard let object = try JSONSerialization.jsonObject(with: body) as? [String: Any] else {
            throw DemoError.unexpected("not a JSON object")
        }
        return object
    }
}

enum DemoError: LocalizedError {
    case unexpected(String)
    /// The screen has already shown its own error: an answer with code 200 can still be a failure
    case handled
    var errorDescription: String? {
        if case .unexpected(let text) = self { return text }
        return nil
    }
}

/// Sends requests the plain way, with URLSession: Phonescope sees them through the Wi-Fi proxy.
final class Network {
    static let shared = Network()
    var token: String?

    private let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: config)
    }()

    func send(_ method: String, _ url: String, json body: [String: Any]? = nil) async throws -> Response {
        var request = URLRequest(url: URL(string: url)!)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(UUID().uuidString, forHTTPHeaderField: "X-Request-Id")
        if let token, url.hasPrefix(API.json) {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        if let body {
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let start = Date()
        do {
            let (data, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            log.debug("\(method, privacy: .public) \(url, privacy: .public) → \(code)")
            return Response(code: code, body: data, ms: Int(Date().timeIntervalSince(start) * 1000))
        } catch {
            log.error("\(method, privacy: .public) \(url, privacy: .public) failed: \(error.localizedDescription, privacy: .public)")
            throw error
        }
    }

    /// What a tester should read instead of an error code.
    static func explain(_ error: Error) -> String {
        guard let error = error as? URLError else { return "Error: \(error.localizedDescription)" }
        switch error.code {
        case .timedOut:
            return "Server is not responding (timeout)"
        case .notConnectedToInternet, .networkConnectionLost, .cannotFindHost, .cannotConnectToHost:
            return "No internet connection"
        case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasUnknownRoot,
             .serverCertificateNotYetValid, .serverCertificateHasBadDate, .clientCertificateRejected:
            return "Secure connection failed: is the proxy certificate installed and trusted?"
        default:
            return "Network error: \(error.localizedDescription)"
        }
    }
}
