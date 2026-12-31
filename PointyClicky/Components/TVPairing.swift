// Android: components/TVPairing.kt (android/app/src/main/java/app/apexx/pointyclicky/)
// TVPairing.swift — TV casting (docs/tv/POC.md): Setup's TV card, the one
// place a TV is connected (30 Dec 2026). Not connected: Connect, which opens PLAY ON TV (the code
// the TV shows). Connected: the TV's name and Disconnect, which forgets the pairing. A phone casts only
// to a TV connected here, and the pause menu's TV button is there only while one is. The card touches
// no network itself: Connect does, and a connected TV (TVCast.start).
import SwiftUI

struct TVPairingPanel: View {
    @Environment(\.theme) private var theme
    @State private var pairing = false

    var body: some View {
        let cast = TVCast.shared
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: TVWords.card)
            PixelText(TVWords.setup, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            if cast.paired.isEmpty {
                PixelButton(TVWords.connect, icon: "tv", style: .secondary, fullWidth: true) { connect() }
            }
            ForEach(cast.paired) { tv in
                PixelHStack(spacing: Space.row) {
                    PixelIcon("tv", color: cast.found.contains { $0.id == tv.id } ? theme.amber : theme.dim)
                    PixelText(tv.name, color: theme.cream)
                    Spacer()
                    PixelButton(TVWords.disconnect, style: .ghost) { cast.unpair(tv.id)}
                }
            }
        }
        // PLAY ON TV, over the whole screen.
        .fullScreenCover(isPresented: $pairing) {
            Overlay { TVPairSheet { pairing = false } }
            .presentationBackground(.clear)
        }
        .onChange(of: pairing) { _, open in if !open { cast.connectDone() } }
        .onAppear {
            cast.start()                                       // nothing unless a TV is connected
            if DevArgs.has("-tv-pick") { connect() }          // dev: Connect pressed
        }
    }

    private func connect() { TVCast.shared.connectAsked(); pairing = true }
}
