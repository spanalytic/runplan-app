import SwiftUI
import Watch
import WatchKit

/// The same colours and type as the Galaxy Watch app (wear/, Look.kt), on Apple's black.
enum Look {
    static let amber = Color(rgb: 0xE2A93B)
    static let signal = Color(rgb: 0x2457F5)
    /// "Ease off": the app's blue, light enough to read on black.
    static let blue = Color(rgb: 0x6E92FF)
    static let good = Color(rgb: 0x4FBF95)
    /// Buttons and cards.
    static let panel = Color(rgb: 0x1F2937)
    static let soft = Color(rgb: 0xA9B4C2)
    static let red = Color(rgb: 0xFF8A73)

    static func zone(_ code: String) -> Color {
        switch code {
        case "E": return Color(rgb: 0x43A86F)
        case "M", "HM": return Color(rgb: 0x3C7DD9)
        case "T": return Color(rgb: 0xD99A1C)
        case "I", "H": return Color(rgb: 0xE2512E)
        case "R": return Color(rgb: 0xA447C9)
        case "G": return signal
        default: return Color(rgb: 0xC3CAD3)
        }
    }

    static func tone(_ t: WatchFace.Tone) -> Color? {
        switch t {
        case .good: return good
        case .speedUp: return amber
        case .easeOff: return blue
        default: return nil
        }
    }
}

extension Color {
    init(rgb: UInt32) {
        self.init(red: Double((rgb >> 16) & 0xFF) / 255, green: Double((rgb >> 8) & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255)
    }
}

extension View {
    /// The app's condensed type. It grows with the text size set on the watch.
    func type(_ size: CGFloat, bold: Bool = false, _ color: Color = .white) -> some View {
        font(.custom(bold ? "BarlowCondensed-Bold" : "BarlowCondensed-SemiBold", size: size, relativeTo: .body))
            .monospacedDigit()
            .foregroundStyle(color)
    }
}

extension View {
    /// A few words in the corner beside the clock, on the clock's own line, so they take no room from the page.
    func corner(_ text: String, bold: Bool = false, _ color: Color = Look.soft) -> some View {
        overlay {
            GeometryReader { g in
                let edge = g.size.width * 0.075
                Text(text).type(18, bold: bold, color).lineLimit(1).minimumScaleFactor(0.7)
                    .frame(width: g.size.width - 2 * edge - 60, height: 22, alignment: .leading)
                    .position(x: (g.size.width - 60) / 2, y: -14.5 - g.safeAreaInsets.top / 4)   // the clock's line, on every size
            }
            .allowsHitTesting(false)
        }
    }
}

/// Watches up to 44 mm have less room for the numbers.
let smallWatch = WKInterfaceDevice.current().screenBounds.height < 230

/// The main thing to press on a screen.
struct Pill: View {
    let text: String
    var color = Look.signal
    var ink = Color.white
    var size: CGFloat = 20
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(text).type(size, bold: true, ink).lineLimit(1).minimumScaleFactor(0.7)
                .padding(.horizontal, 6)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(color, in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

struct RoundIcon: View {
    let icon: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 19, weight: .bold)).foregroundStyle(.white)
                .frame(width: 44, height: 44)
                .background(Look.panel, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// A line in a list: a coloured edge, a title and what's in it.
struct ListLine: View {
    let title: String
    let about: String
    let edge: Color

    var body: some View {
        HStack(spacing: 10) {
            Capsule().fill(edge).frame(width: 5, height: 28)
            VStack(alignment: .leading, spacing: 0) {
                Text(title).type(18).lineLimit(1)
                Text(about).type(15, Look.soft).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 50)
        .background(Look.panel, in: RoundedRectangle(cornerRadius: 16))
        .accessibilityElement(children: .combine)
    }
}

/// Something to say, and a button to move on. It scrolls, so larger text is never cut off.
struct Note: View {
    let title: String
    let text: String
    let button: String
    let action: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                Text(title).type(21, bold: true)
                Text(text).type(16, Look.soft).multilineTextAlignment(.center)
                Pill(text: button, action: action).padding(.top, 4)
            }
            .padding(.horizontal, 8)
        }
    }
}
