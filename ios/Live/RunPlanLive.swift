import ActivityKit
import SwiftUI
import WidgetKit

/// The run on the lock screen and in the Dynamic Island: what's left of the step, the pace and the
/// workout time, as on Android. The clocks tick by themselves between the app's updates.
@main
struct RunPlanLive: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RunActivity.self) { context in
            LockScreenView(run: context.state)
                .activityBackgroundTint(.ink)
                .activitySystemActionForegroundColor(.white)
                .widgetURL(.run)
        } dynamicIsland: { context in
            let run = context.state
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Left(run: run).font(.title2.weight(.bold)).padding(.leading, 6) }
                DynamicIslandExpandedRegion(.trailing) { Text(run.pace).font(.title2.weight(.bold)).monospacedDigit().padding(.trailing, 6) }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack { Text(run.step).lineLimit(1); Spacer(); Total(run: run) }.font(.subheadline)
                        StepBar(run: run)
                    }.padding(.horizontal, 6)
                }
            } compactLeading: {
                Image(systemName: "figure.run").foregroundStyle(Color.signalLight)
            } compactTrailing: {
                Left(run: run, short: true).font(.caption.weight(.bold)).frame(maxWidth: 52)
            } minimal: {
                Image(systemName: "figure.run").foregroundStyle(Color.signalLight)
            }
            .widgetURL(.run)
        }
    }
}

private struct LockScreenView: View {
    let run: RunActivity.ContentState

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(run.step).lineLimit(1)
                Spacer()
                Total(run: run)
            }.font(.subheadline.weight(.medium)).foregroundStyle(.white.opacity(0.8))
            HStack(alignment: .firstTextBaseline) {
                Left(run: run)
                Spacer()
                Text(run.pace).monospacedDigit()
            }.font(.system(size: 34, weight: .bold).width(.condensed)).lineLimit(1).minimumScaleFactor(0.7)
            StepBar(run: run)
        }
        .foregroundStyle(.white)
        .padding(16)
    }
}

/// The time or distance left in the step. A step that waits for a tap has neither, so it shows nothing here.
private struct Left: View {
    let run: RunActivity.ContentState
    var short = false

    var body: some View {
        if let end = run.endsAt {
            if short {
                Text(timerInterval: Date.now...max(end, .now), countsDown: true).monospacedDigit().multilineTextAlignment(.trailing)
            } else {
                // the clock takes all the width it can get, so it's given its text's own size
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(clock(end)).monospacedDigit().hidden()
                        .overlay(alignment: .leading) { Text(timerInterval: Date.now...max(end, .now), countsDown: true).monospacedDigit() }
                    Text("left")
                }
            }
        } else if let left = run.left {
            Text(short ? left.replacingOccurrences(of: " left", with: "") : left).monospacedDigit()
        } else {
            Text(short ? run.total : "")
        }
    }

    private func clock(_ end: Date) -> String {
        let s = max(0, Int(end.timeIntervalSinceNow.rounded(.up)))
        return s >= 3600 ? "0:00:00" : s >= 600 ? "00:00" : "0:00"
    }
}

private struct Total: View {
    let run: RunActivity.ContentState

    var body: some View {
        if let start = run.startedAt {
            Text(timerInterval: start...start.addingTimeInterval(24 * 3600), countsDown: false).monospacedDigit().multilineTextAlignment(.trailing).frame(maxWidth: 90, alignment: .trailing)
        } else {
            Text(run.total).monospacedDigit()
        }
    }
}

/// How far through the step.
private struct StepBar: View {
    let run: RunActivity.ContentState

    var body: some View {
        if let progress = run.progress {
            ProgressView(value: min(max(progress, 0), 1)).tint(.signalLight)
        }
    }
}

private extension Color {
    static let ink = Color(red: 0x16 / 255, green: 0x20 / 255, blue: 0x2E / 255)
    /// The app's blue, lighter so it shows on dark.
    static let signalLight = Color(red: 0x7F / 255, green: 0x9D / 255, blue: 1)
}

private extension URL {
    static let run = URL(string: "runplan://run")!
}
