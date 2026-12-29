import ActivityKit
import Foundation
import Shared

/// Puts the run on the lock screen and in the Dynamic Island. The app tells it what to show; the
/// drawing is in Live/RunPlanLive.swift.
class LiveRun: NSObject, LockScreen {
    private var activity: Activity<RunActivity>?
    /// One update after another, so an old one can't land last.
    private var last: Task<Void, Never>?

    func show(run: LockScreenRun) {
        let state = RunActivity.ContentState(
            step: run.step, left: run.left, endsAt: date(run.endsAt), pace: run.pace,
            startedAt: date(run.startedAt), total: run.total, progress: run.progress < 0 ? nil : run.progress)
        let content = ActivityContent(state: state, staleDate: nil)
        if let activity {
            let before = last
            last = Task { await before?.value; await activity.update(content) }
        } else {
            // refused if they have switched Live Activities off for the app: the run carries on without
            activity = try? Activity.request(attributes: RunActivity(), content: content)
        }
    }

    func end() {
        activity = nil
        let before = last
        let open = Activity<RunActivity>.activities
        last = Task { await before?.value; for a in open { await a.end(nil, dismissalPolicy: .immediate) } }
    }

    private func date(_ s: Double) -> Date? { s > 0 ? Date(timeIntervalSince1970: s) : nil }
}
