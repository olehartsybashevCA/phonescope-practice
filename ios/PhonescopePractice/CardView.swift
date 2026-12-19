import SwiftUI

/// A product card with a deliberate memory leak, for trying Phonescope's leak check.
///
/// The classic mistake: the screen subscribes to an app-wide list of listeners and never unsubscribes.
/// The list keeps the closed screen's data alive, and with it its 4 MB "photo", so every open-and-back
/// adds 4 MB that never comes back. With "leak" off the screen unsubscribes when it closes, as it should.
final class CardData {
    /// App-wide "cart changed" listeners: lives as long as the app does
    static var cartListeners: [CardData] = []
    static let photoBytes = 4 * 1024 * 1024

    let photo: UnsafeMutableRawPointer

    init() {
        photo = .allocate(byteCount: Self.photoBytes, alignment: 16)
        // A decoded photo: written through, so the memory is really taken, not just reserved
        for i in stride(from: 0, to: Self.photoBytes, by: 512) {
            photo.storeBytes(of: UInt8(truncatingIfNeeded: i), toByteOffset: i, as: UInt8.self)
        }
    }

    deinit { photo.deallocate() }
}

struct CardView: View {
    let leak: Bool
    @State private var data: CardData?
    @State private var kept = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(leak ? "Product card (leaks)" : "Product card (fixed)").font(.title2.bold())
            Text(leak
                 ? "This screen forgets to unsubscribe, so it stays in memory after you go back: +4 MB every time.\n\nScreens kept: \(kept)"
                 : "This screen unsubscribes when closed, so its memory is freed after you go back.")
                .foregroundStyle(.secondary)
            Spacer()
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
        .onAppear {
            let card = CardData()
            CardData.cartListeners.append(card)
            data = card
            kept = CardData.cartListeners.count
            log.info("Details opened, leak=\(leak), kept=\(kept)")
        }
        .onDisappear {
            // The fix: forgetting this line is the leak
            if !leak, let data { CardData.cartListeners.removeAll { $0 === data } }
            data = nil
        }
    }
}
