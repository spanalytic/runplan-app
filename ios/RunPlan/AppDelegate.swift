import Shared
import UIKit

/// The iPhone app is a thin shell: the screens, the plan and the recording are Kotlin, shared with
/// Android (shared/src/iosMain has the iPhone's own parts). Swift only does what Apple allows
/// nowhere else, such as the run on the lock screen.
@main
class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        IosApp.shared.start(lockScreen: LiveRun())
        return true
    }
}

class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = RootController()
        window.makeKeyAndVisible()
        self.window = window
        IosApp.shared.shown()
        if !options.urlContexts.isEmpty { IosApp.shared.openRun() }
    }

    /// The run on the lock screen was tapped (runplan://run).
    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) {
        IosApp.shared.openRun()
    }
}

/// Holds the shared screens and turns the clock and battery white over a dark page.
class RootController: UIViewController {
    override var preferredStatusBarStyle: UIStatusBarStyle { IosApp.shared.darkPage ? .lightContent : .darkContent }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(named: "Paper")
        let screens = IosApp.shared.screen()
        addChild(screens)
        screens.view.frame = view.bounds
        screens.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(screens.view)
        screens.didMove(toParent: self)
        IosApp.shared.onDarkPage = { [weak self] in self?.setNeedsStatusBarAppearanceUpdate() }
    }
}
