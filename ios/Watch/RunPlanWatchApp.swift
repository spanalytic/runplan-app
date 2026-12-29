import SwiftUI
import Watch
import WatchKit

/// The Apple Watch app. Swift only draws it: recording, coaching, the plan and the link to the iPhone
/// are Kotlin (applewatch/, on the same core as the Galaxy Watch app).
@main
struct RunPlanWatchApp: App {
    @WKApplicationDelegateAdaptor(Delegate.self) private var delegate

    var body: some Scene {
        WindowGroup { Root(model: .shared) }
    }
}

final class Delegate: NSObject, WKApplicationDelegate {
    func applicationDidFinishLaunching() {
        WatchApp.shared.onChange = { Model.shared.objectWillChange.send() }
        WatchApp.shared.start()
    }

    func applicationDidBecomeActive() { WatchApp.shared.shown() }
}

/// Redraws the screens when the Kotlin side says something has changed.
final class Model: ObservableObject {
    static let shared = Model()
}

/// One thing at a time: a run being recorded comes first, then the plan.
struct Root: View {
    @ObservedObject var model: Model
    @Environment(\.isLuminanceReduced) private var dimmed

    var body: some View {
        let app = WatchApp.shared
        if let run = app.run {
            RunPages(run: run, dimmed: dimmed)
        } else if app.locationOff {
            Note(title: "Location is off", text: "RunPlan can't measure a run without your exact location. On your watch, open Settings, Privacy & Security, Location Services, then RunPlan.",
                 button: "OK") { app.close() }
        } else {
            NavigationStack { HomePage(plan: app.plan, waiting: Int(app.waiting), today: app.today) }
        }
    }
}
