import SwiftUI
import Watch

/// A run being recorded on the watch, from getting ready to done.
struct RunPages: View {
    let run: RunView
    let dimmed: Bool

    private var app: WatchApp { WatchApp.shared }

    var body: some View {
        switch run.phase {
        case .ready:
            NavigationStack {
                Ready(run: run).toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button { app.discard() } label: { Image(systemName: "chevron.left") }.accessibilityLabel("Back")
                    }
                }
            }
        case .countdown:
            VStack(spacing: 0) {
                Text("Starting in").type(19, Look.soft)
                Text("\(run.countdown)").type(90, bold: true)
            }
        case .done: Done(run: run)
        case .paused: Paused(face: run.face)
        default:
            if dimmed { Dimmed(face: run.face) } else { Running(face: run.face) }
        }
    }
}

private struct Ready: View {
    let run: RunView

    var body: some View {
        VStack(spacing: 0) {
            Text(run.title).type(17, Look.soft).lineLimit(1)
            Text(run.gpsOk ? "Ready" : "Finding GPS").type(34, bold: true).lineLimit(1).minimumScaleFactor(0.8)
            if !run.gpsOk { Text("Stand still outside").type(16, Look.soft) }
            Pill(text: "Start") { WatchApp.shared.go() }.padding(.top, 10)
        }
        .padding(.horizontal, 8)
    }
}

/// The run itself: pace, target and what's left, with the whole run's numbers a swipe away.
private struct Running: View {
    let face: WatchFace

    var body: some View {
        TabView {
            StepNumbers(face: face)
            RunNumbers(face: face)
        }
        .tabViewStyle(.page)
        .corner(face.words, bold: face.tone != .plain, Look.tone(face.tone) ?? Look.soft)
    }
}

private struct StepNumbers: View {
    let face: WatchFace

    var body: some View {
        VStack(spacing: 0) {
            // off pace, the pace itself turns amber (speed up) or blue (ease off) with the words
            Text(face.pace).type(smallWatch ? 48 : 60, bold: true, face.offPace ? Look.tone(face.tone) ?? .white : .white)
                .fixedSize().padding(.vertical, -6)
            Text(face.aim).type(17, face.racing ? .white : Look.soft).fixedSize()
            if face.progress >= 0 {
                StepBar(progress: face.progress, color: Look.zone(face.zoneCode)).padding(.vertical, 5)
            }
            if let left = face.left { Text(left).type(smallWatch ? 26 : 30, bold: true).fixedSize() }
            HStack(spacing: 10) {
                RoundIcon(icon: "pause.fill", label: "Pause") { WatchApp.shared.pause() }
                if let next = face.next {
                    if face.waits { Pill(text: next) { WatchApp.shared.next() }.frame(width: 84) }
                    else { RoundIcon(icon: "forward.end.fill", label: "Skip to the next step") { WatchApp.shared.next() } }
                }
            }
            .padding(.top, face.waits ? 8 : 3)
        }
        .padding(.horizontal, 10)
        // clear of the dots at the bottom
        .frame(maxHeight: .infinity, alignment: smallWatch ? .top : .center)
    }
}

/// How far through the step.
private struct StepBar: View {
    let progress: Double
    let color: Color

    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.18))
                Capsule().fill(color).frame(width: max(g.size.height, g.size.width * progress))
            }
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }
}

/// The whole run so far, and what comes next.
private struct RunNumbers: View {
    let face: WatchFace

    var body: some View {
        VStack(spacing: 0) {
            Text(face.distance).type(smallWatch ? 40 : 48, bold: true).fixedSize()
            Text(face.time).type(30, bold: true).fixedSize()
            Text(face.average).type(17, Look.soft).fixedSize()
            if let after = face.after {
                Text(after).type(16).multilineTextAlignment(.center).lineLimit(2).fixedSize(horizontal: false, vertical: true).padding(.top, 4)
            }
        }
        .padding(.horizontal, 10)
    }
}

/// Paused: carry on or finish. Finishing asks first, since it can't be undone.
private struct Paused: View {
    let face: WatchFace
    @State private var finishing = false

    var body: some View {
        VStack(spacing: 7) {
            VStack(spacing: 0) {
                Text(finishing ? "Finish this run?" : "Paused").type(finishing ? 21 : 26, bold: true)
                Text("\(face.distance) in \(face.time)").type(17, Look.soft)
            }
            if finishing {
                Pill(text: "Save run") { WatchApp.shared.finish() }
                HStack(spacing: 7) {
                    Pill(text: "Discard", color: Look.panel, ink: Look.red, size: 17) { WatchApp.shared.discard() }
                    Pill(text: "Back", color: Look.panel, size: 17) { finishing = false }
                }
            } else {
                Pill(text: "Resume") { WatchApp.shared.resume() }
                Pill(text: "Finish", color: Look.panel) { finishing = true }
            }
        }
        .padding(.horizontal, 8)
    }
}

private struct Done: View {
    let run: RunView

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                Text(run.face.distance).type(smallWatch ? 38 : 46, bold: true).fixedSize()
                Text(run.face.time).type(25, bold: true)
                if let verdict = run.verdict { Text(verdict).type(17, run.good ? Look.good : Look.amber) }
                HStack(spacing: 4) {
                    if run.onPhone { Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Look.good) }
                    Text(run.onPhone ? "On your iPhone" : "Waiting for your iPhone").type(16, run.onPhone ? Look.soft : Look.amber)
                }
                Pill(text: "OK", color: Look.panel) { WatchApp.shared.close() }.padding(.top, smallWatch ? 4 : 8)
            }
            .padding(.horizontal, 8)
            .padding(.top, smallWatch ? -8 : 0)
        }
        .corner("Done")
    }
}

/// With the wrist down: few lit pixels, and nothing that goes out of date in seconds.
private struct Dimmed: View {
    let face: WatchFace

    var body: some View {
        VStack(spacing: 0) {
            Text(face.step).type(18, .gray).lineLimit(1)
            Text(face.distance).type(smallWatch ? 44 : 54, Look.soft)
            Text(face.minutes).type(27, Look.soft)
        }
    }
}
