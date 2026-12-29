import XCTest

/// Drives the watch app as a person would, saving a picture of each screen into $SHOTS. Run by
/// .github/workflows/apple-watch.yml: testSession with a plan put there by make_plan.py, and
/// testWithPhone with an iPhone that has one, both while the simulator is given a moving location.
final class RunPlanWatchUITests: XCTestCase {
    let app = XCUIApplication()

    override func setUp() { continueAfterFailure = false }

    /// Today's session, from the plan to a run waiting for the iPhone.
    func testSession() {
        app.launch()
        see("Intervals")
        shot("1-home")
        app.swipeUp(velocity: .slow); sleep(1); shot("2-others")
        app.swipeDown(); app.swipeDown(); sleep(1)
        tap("Start")
        ready()
        tap("Start"); sleep(2)
        shot("4-countdown")
        sleep(20); shot("5-warm-up")
        sleep(35); shot("6-interval")
        app.swipeLeft(); sleep(2); shot("7-numbers"); app.swipeRight(); sleep(1)
        sleep(15); shot("8-recovery")
        sleep(75); shot("9-cool-down")
        finish("session")
        tap("OK")
        see("Intervals"); shot("13-home-after")
    }

    /// The plan comes from the iPhone, and the run goes back to it.
    func testWithPhone() {
        let free = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Free run'")).firstMatch
        // An app put on the watch by a Mac, not by its iPhone, can be opened before the watch has linked the two:
        // it then hears nothing until it is opened again.
        for attempt in 1...6 {
            app.launch()
            if app.staticTexts["Other sessions"].waitForExistence(timeout: 25) { break }
            shot("phone-1-no-plan-\(attempt)")
            app.terminate()
        }
        XCTAssertTrue(app.staticTexts["Other sessions"].exists, "No plan from the iPhone:\n\(app.debugDescription)")
        shot("phone-2-plan")
        for _ in 0..<4 where !free.isHittable { app.swipeUp(velocity: .slow) }
        free.tap()
        ready()
        tap("Start"); sleep(45)
        shot("phone-3-running")
        finish("phone")
        XCTAssertTrue(app.staticTexts["On your iPhone"].waitForExistence(timeout: 90), "The run didn't reach the iPhone:\n\(app.debugDescription)")
        shot("phone-4-on-iphone")
    }

    // MARK: - Helpers

    /// Past the questions the first run brings up, to a GPS fix. The question about Health belongs to another
    /// app, so where its buttons can't be found it is answered by where they are, and closed as a last resort:
    /// a run is recorded without Health too.
    private func ready() {
        let owners = [app] + ["com.apple.Carousel", "com.apple.HealthPrivacyService", "com.apple.NanoHealthPrivacy"].map { XCUIApplication(bundleIdentifier: $0) }
        let answers = ["Allow While Using App", "Review", "Turn On All", "All Requested Data", "Next", "Allow", "Done"]
        for i in 0..<12 {
            if app.staticTexts["Ready"].waitForExistence(timeout: 5) { shot("3-ready"); return }
            shot("3-asked-\(i)")
            if app.staticTexts["Finding GPS"].exists { continue }
            if i < 3 { print("On screen, \(i):\n\(owners[1].debugDescription)") }
            if let b = owners.lazy.flatMap({ o in answers.lazy.map { o.buttons[$0].firstMatch } }).first(where: { $0.exists && $0.isHittable }) {
                print("Answered with \(b.label)"); b.tap()
            } else if i < 8 {
                app.swipeUp(); sleep(1); point(0.5, 0.85).tap()
            } else {
                point(0.1, 0.1).tap()
            }
        }
        XCTFail("Never got a GPS fix:\n\(app.debugDescription)")
    }

    private func point(_ x: Double, _ y: Double) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }

    private func finish(_ name: String) {
        tap("Pause"); see("Paused"); shot("\(name)-10-paused")
        tap("Finish"); see("Finish this run?"); shot("\(name)-11-finish")
        tap("Save run"); see("Done"); sleep(1); shot("\(name)-12-done")
    }

    private func any(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func see(_ label: String) {
        if any(label).waitForExistence(timeout: 15) { return }
        shot("missing-\(label.prefix(20))")
        XCTFail("No \"\(label)\" on the screen:\n\(app.debugDescription)")
    }

    private func tap(_ label: String) {
        let b = app.buttons[label].firstMatch
        if !b.waitForExistence(timeout: 15) { shot("missing-\(label.prefix(20))"); XCTFail("No \"\(label)\" button:\n\(app.debugDescription)") }
        b.tap()
    }

    private func shot(_ name: String) {
        let env = ProcessInfo.processInfo.environment
        let dir = env["SHOTS"] ?? NSTemporaryDirectory()
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(env["SIZE"] ?? "")\(name).png"))
    }
}
