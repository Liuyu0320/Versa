import SwiftUI

@main
struct VersaApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = AppStore.shared

    var body: some Scene {
        WindowGroup {
            MainShellView(store: store)
                .preferredColorScheme(store.preferredColorScheme)
                .task {
                    await store.boot()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    switch newPhase {
                    case .background:
                        store.handleDidEnterBackground()
                    case .active:
                        store.handleWillEnterForeground()
                    default:
                        break
                    }
                }
        }
    }
}
