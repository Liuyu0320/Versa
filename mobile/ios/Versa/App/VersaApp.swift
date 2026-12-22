import SwiftUI

@main
struct VersaApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = AppStore.shared

    private var isRunningUnitTests: Bool {
        ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
    }

    var body: some Scene {
        WindowGroup {
            if isRunningUnitTests {
                Color.black
            } else {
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
}
