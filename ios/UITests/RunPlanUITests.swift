import XCTest

/// Drives the app as a person would, saving a picture of each page into $SHOTS. Run by
/// .github/workflows/ios.yml, in this order: testSetup on a fresh install, testPages and
/// testFiles with a made-up save (make_save.py), then testRecording while the simulator is given a moving location.
final class RunPlanUITests: XCTestCase {
    let app = XCUIApplication()
    let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() { continueAfterFailure = false }

    func testSetup() {
        app.launch()
        see("How much running have you done?")
        shot("setup-1-level")
        tap("Regular runner"); tap("Continue")
        see("What's a recent race or all-out effort?")
        let boxes = app.textFields.count > 0 ? app.textFields : app.textViews
        XCTAssertGreaterThanOrEqual(boxes.count, 3, app.debugDescription)
        boxes.element(boundBy: 1).tap()
        _ = app.keyboards.firstMatch.waitForExistence(timeout: 20)   // slow to come the first time, and what's typed before it is lost
        app.typeText("27")
        boxes.element(boundBy: 2).tap(); app.typeText("30")
        see("That predicts")
        shot("setup-2-fitness")
        tap("Continue"); see("What are you training for?"); tap("10K"); shot("setup-3-goal")
        tap("Continue"); see("Is your race hilly?")
        tap("Continue"); see("When's race day?"); shot("setup-4-race")
        tap("Continue"); see("Which days can you run?"); shot("setup-5-days")
        tap("Continue"); see("How much are you running now?"); shot("setup-6-distance")
        tap("Build my plan")
        see("Settings"); shot("setup-7-plan")
    }

    func testPages() {
        app.launch()
        see("Settings")
        pictures("plan")
        tap("Details"); pictures("session"); tap("Back")
        tap("Race day plan"); pictures("race", 2); tap("Back")
        tap("Runs"); sleep(15); pictures("runs")   // the maps load the first time
        tap("Progress"); pictures("progress", 5)
        tap("Settings"); pictures("settings", 3)
        openRun()
        pictures("summary", 4)
        openRun()
        tap("Map of your run"); sleep(8)
        shot("map")
        app.pinch(withScale: 3, velocity: 2); sleep(4)
        shot("map-closer")
    }

    /// What only the iPhone does its own way: sharing, the way to Strava, and backups through the Files page.
    func testFiles() {
        continueAfterFailure = true
        openRun()
        tap("More options"); tap("Export"); tap("Export all"); sleep(10)
        shot("export")

        openRun()
        tap("More options"); tap("Upload to Strava"); see("Saved for Strava")
        shot("strava-1")
        tap("Open Strava"); sleep(12)
        shot("strava-2")

        openSettings()
        find("Back up my plan and runs").tap()
        let save = app.buttons["Save"]   // the Files page is slow to come the first time
        XCTAssertTrue(save.waitForExistence(timeout: 40)); sleep(2)
        shot("backup-1")
        save.tap(); sleep(3)
        shot("backup-2")

        openSettings()
        find("Restore a backup").tap()
        _ = app.buttons["Browse"].waitForExistence(timeout: 40)
        let file = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'runplan-backup'")).firstMatch
        for place in ["Browse", "Browse", "On My iPhone", "RunPlan"] where !file.exists {
            let e = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", place, place + ",")).firstMatch
            if e.waitForExistence(timeout: 4) { e.tap(); sleep(3) }
        }
        shot("restore-1")
        if file.exists { file.tap(); sleep(3) } else { print(app.debugDescription) }
        shot("restore-2")
        tap("Restore"); sleep(4)
        shot("restore-3")
    }

    /// A built workout, with its warm-up skipped: two hard runs with the phone locked part of the time.
    func testRecording() {
        app.launch()
        see("Settings")
        if any("Build a workout", wait: 3).exists { tap("Build a workout") } else {
            tap("Start workout")
            if any("Build my own", wait: 3).exists { tap("Build my own") }
        }
        see("Warm-up")
        shot("build")
        tap("Start workout")
        // the location question, the first time
        let allow = springboard.buttons["Allow While Using App"]
        if allow.waitForExistence(timeout: 5) { shot("run-0-allow", springboard); allow.tap() }
        see("Ready", wait: 40)
        shot("run-1-ready")
        tap("Start"); sleep(2)
        shot("run-2-countdown")
        sleep(25)
        shot("run-3-warm-up")
        tap("Skip step"); sleep(40)
        shot("run-4-interval")

        // locked: the run must go on, and show on the lock screen
        XCUIDevice.shared.perform(NSSelectorFromString("pressLockButton")); sleep(3)
        XCUIDevice.shared.press(.home); sleep(3)
        shot("run-5-locked", springboard)
        sleep(50)
        shot("run-6-locked-later", springboard)
        springboard.swipeUp(); sleep(2)
        app.activate(); sleep(2)
        shot("run-7-unlocked")
        XCUIDevice.shared.press(.home); sleep(3)
        shot("run-8-island", springboard)
        app.activate()

        tap("Pause"); sleep(2); shot("run-9-paused"); tap("Resume")
        tap("Skip step"); sleep(12)
        tap("Finish"); see("Finish this run?"); shot("run-10-finish")
        tap("Save run")
        see("Export", wait: 20, orMenu: true)
        sleep(12)
        pictures("after", 2)
    }

    // MARK: - Helpers

    /// Starts the app afresh, which also closes whatever was open, and opens a run.
    private func openRun() {
        app.terminate(); app.launch()
        tap("Runs"); sleep(2)
        tap("Tempo intervals"); sleep(8)
    }

    private func openSettings() {
        app.terminate(); app.launch()
        tap("Settings"); sleep(1)
    }

    /// Scrolls down to it.
    private func find(_ label: String) -> XCUIElement {
        let e = any(label, wait: 2)
        for _ in 0..<8 where !(e.exists && e.isHittable && e.frame.maxY < app.frame.height * 0.85) { app.swipeUp(velocity: .slow); sleep(1) }
        return e
    }

    /// Anything on the page that says exactly this, or is named this for people who can't see it.
    private func any(_ label: String, wait: TimeInterval = 15) -> XCUIElement {
        let e = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
        _ = e.waitForExistence(timeout: wait)
        return e
    }

    private func see(_ label: String, wait: TimeInterval = 15, orMenu: Bool = false) {
        if any(label, wait: wait).exists { return }
        if orMenu, any("More options", wait: 5).exists { return }
        shot("missing-\(label.prefix(20))")
        XCTFail("No \"\(label)\" on the page:\n\(app.debugDescription)")
    }

    private func tap(_ label: String) { see(label); any(label).tap() }

    /// The page, then the page scrolled down [times] times.
    private func pictures(_ name: String, _ times: Int = 1) {
        sleep(2)
        shot(name)
        for i in 0..<times { app.swipeUp(velocity: .slow); sleep(2); shot("\(name)-\(i + 1)") }
    }

    private func shot(_ name: String, _ of: XCUIApplication? = nil) {
        let dir = ProcessInfo.processInfo.environment["SHOTS"] ?? NSTemporaryDirectory()
        let png = XCUIScreen.main.screenshot().pngRepresentation
        try? png.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
    }
}
