// Android: screens/GOGGuide.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UniformTypeIdentifiers

/// Where downloads land, and PointyClicky's permission to look there. Only
/// on the GOG screen's download-it-myself route (10 Nov 2026): asked
/// the first time, remembered after, with a small Change folder once it's
/// known. iOS only lets an app read a folder the person has picked in
/// Files, once; after that the app keeps the key. It only looks while a GOG
/// screen is open.
struct DownloadsFolderPanel: View {
    @Environment(\.theme) private var theme
    @State private var picking = false
    private var downloads: Downloads { Downloads.shared }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if downloads.granted {
                PixelHStack(spacing: Space.gap) {
                    PixelIcon("folder", color: theme.cyan)
                    PixelText(downloads.folderLabel, face: .small, color: theme.muted).lineLimit(1)
                    PixelSpacer(Space.gap)
                    PixelButton("Change folder", style: .ghost) { picking = true }
                }
            } else {
                PixelText("Which folder do your downloads go to?", color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                PixelText("Pick it once and PointyClicky spots the game the moment it lands. Safari's is iCloud Drive › Downloads unless you've changed it; other browsers keep their own folder in Files.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Choose the folder", icon: "folder", style: .secondary, fullWidth: true) { picking = true }
            }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.folder]) { result in
            if case .success(let url) = result { downloads.grant(url) }
        }
    }
}
