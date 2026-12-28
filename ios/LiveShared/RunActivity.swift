import ActivityKit
import Foundation

/// What the lock screen shows of a run. See LockScreenRun in shared/src/iosMain for what each means.
struct RunActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var step: String
        var left: String?
        var endsAt: Date?
        var pace: String
        var startedAt: Date?
        var total: String
        var progress: Double?
    }
}
