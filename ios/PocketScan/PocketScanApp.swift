import SwiftUI

/// PocketScan for iPhone.
///
/// The app object owns the two things every screen needs: the **library** (scans, folders, the
/// bin, and the files on disk) and the **update check**. Both are shared rather than re-created
/// per screen, so the home grid and a document screen can never disagree about a name.
@main
struct PocketScanApp: App {

    @StateObject private var store = LibraryStore()
    @StateObject private var updates = UpdateChecker()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            HomeView(updates: updates)
                .environmentObject(store)
                .tint(.accentColor)
                .task {
                    // One quiet check on launch: if the Android release went up, this finds it.
                    await updates.check()
                }
                .onChange(of: scenePhase) { _, phase in
                    // Coming back from the background is when a phone has been away long
                    // enough for a new release to exist.
                    if phase == .active {
                        Task { await updates.check() }
                    }
                }
        }
    }
}
