import SwiftUI
import Watch

/// Today's session with one button to start it; a free run and the sessions still to come are a scroll away.
struct HomePage: View {
    let plan: WatchPlan?
    let waiting: Int
    let today: Int64

    private var session: WatchSession? { plan?.on(epochDay: today) }
    private var next: WatchSession? { plan?.nextAfter(epochDay: today) }
    private var others: [WatchSession] { plan?.others(today: today) ?? [] }

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                top
                if waiting > 0 {
                    Text(waiting == 1 ? "1 run is waiting for your iPhone" : "\(waiting) runs are waiting for your iPhone")
                        .type(15, Look.amber).multilineTextAlignment(.center)
                }
                if let session, !session.done {
                    Button { WatchApp.shared.prepare(id: nil) } label: { ListLine(title: "Free run", about: "Run as you like", edge: Look.zone("")) }
                        .buttonStyle(.plain)
                }
                if !others.isEmpty { Text("Other sessions").type(16, Look.soft).padding(.top, 6) }
                ForEach(others, id: \.id) { s in
                    NavigationLink { SessionPage(session: s, today: today) } label: {
                        ListLine(title: s.title, about: WatchFace.companion.listed(s: s, today: today), edge: Look.zone(WatchFace.companion.zone(s: s)))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 4)
        }
        .navigationTitle("RunPlan")
        .navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder private var top: some View {
        if plan == nil || plan?.sessions.isEmpty == true {
            Text("To see your plan here, open RunPlan on your iPhone.").type(17, Look.soft).multilineTextAlignment(.center)
            Pill(text: "Free run") { WatchApp.shared.prepare(id: nil) }
        } else if let session, !session.done {
            VStack(spacing: 0) {
                Text("Today").type(16, Look.soft)
                Text(session.title).type(29, bold: true).multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
                Text(session.about).type(16, Look.soft)
            }
            Pill(text: "Start") { WatchApp.shared.prepare(id: session.id) }
        } else {
            VStack(spacing: 0) {
                HStack(spacing: 5) {
                    if session != nil { Image(systemName: "checkmark").font(.system(size: 18, weight: .bold)).foregroundStyle(Look.good) }
                    Text(session == nil ? "Rest day" : "Done today").type(28, bold: true)
                }
                if let next {
                    Text("Next: \(next.title)").type(18)
                    Text(WatchFace.companion.day(epochDay: next.epochDay, today: today)).type(16, Look.soft)
                }
            }
            Pill(text: "Free run", color: Look.panel) { WatchApp.shared.prepare(id: nil) }
        }
    }
}

/// A session from the list: what it is, and Start.
struct SessionPage: View {
    let session: WatchSession
    let today: Int64

    var body: some View {
        VStack(spacing: 0) {
            Text(WatchFace.companion.day(epochDay: session.epochDay, today: today)).type(16, Look.soft)
            Text(session.title).type(29, bold: true).multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
            Text(session.about).type(16, Look.soft)
            Pill(text: "Start now") { WatchApp.shared.prepare(id: session.id) }.padding(.top, 10)
        }
        .padding(.horizontal, 4)
    }
}
