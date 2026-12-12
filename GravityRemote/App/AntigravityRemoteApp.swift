import SwiftUI

@main
struct AntigravityRemoteApp: App {
    @State private var appState = AppState()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootTabView()
                .environment(appState)
                .preferredColorScheme(appState.preferences.appearanceMode.colorScheme)
                .onChange(of: appState.networkMonitor.changeToken) { _, _ in
                    appState.handleNetworkChange()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    appState.handleScenePhaseChange(newPhase)
                }
                .onOpenURL { url in
                    appState.importPairingURL(url)
                }
                .task {
                    if appState.selectedHost != nil {
                        await appState.connectActiveHost()
                    }
                }
        }
    }
}
