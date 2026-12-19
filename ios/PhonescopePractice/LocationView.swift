import CoreLocation
import MapKit
import SwiftUI

/// Where the phone thinks it is: change the location in Phonescope and watch this screen follow.
@MainActor
final class Locator: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published var location: CLLocation?
    @Published var address = ""
    @Published var denied = false

    private let manager = CLLocationManager()
    private let geocoder = CLGeocoder()
    private var lastGeocoded: CLLocation?

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
    }

    func start() {
        manager.requestWhenInUseAuthorization()
        manager.startUpdatingLocation()
    }

    func stop() { manager.stopUpdatingLocation() }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor in self.denied = status == .denied || status == .restricted }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last else { return }
        Task { @MainActor in self.update(last) }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        log.error("Location failed: \(error.localizedDescription, privacy: .public)")
    }

    private func update(_ new: CLLocation) {
        location = new
        log.info("Location \(new.coordinate.latitude), \(new.coordinate.longitude) ±\(Int(new.horizontalAccuracy)) m")
        // The address of the place, at most once per 200 m: Apple limits how often it may be asked
        if lastGeocoded.map({ $0.distance(from: new) > 200 }) ?? true {
            lastGeocoded = new
            geocoder.reverseGeocodeLocation(new) { places, _ in
                let p = places?.first
                let text = [p?.name, p?.locality, p?.country].compactMap { $0 }.joined(separator: ", ")
                Task { @MainActor in self.address = text }
            }
        }
    }
}

struct LocationView: View {
    @StateObject private var locator = Locator()
    @State private var camera: MapCameraPosition = .userLocation(fallback: .automatic)

    var body: some View {
        VStack(spacing: 0) {
            Map(position: $camera) {
                UserAnnotation()
            }
            .mapControls { MapUserLocationButton() }
            VStack(alignment: .leading, spacing: 6) {
                if locator.denied {
                    Text("Location access is off. Turn it on in Settings → Privacy → Location Services → Phonescope Practice.")
                        .foregroundStyle(.red)
                } else if let l = locator.location {
                    Text(locator.address.isEmpty ? "Locating the address…" : locator.address).font(.headline)
                    Text(String(format: "%.5f, %.5f · ±%.0f m", l.coordinate.latitude, l.coordinate.longitude,
                                l.horizontalAccuracy))
                        .font(.system(.footnote, design: .monospaced))
                    if l.speed > 0 {
                        Text(String(format: "Speed %.0f km/h", l.speed * 3.6)).font(.footnote)
                    }
                } else {
                    Text("Waiting for the location…").foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding()
        }
        .navigationTitle("Where am I")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: locator.start)
        .onDisappear(perform: locator.stop)
    }
}
