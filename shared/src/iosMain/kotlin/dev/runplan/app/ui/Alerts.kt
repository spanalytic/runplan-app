package dev.runplan.app.ui

import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene

/** Things shown over the app by the iPhone itself. */
internal object Alerts {
    /** The page on top, which the next one has to be shown from. */
    fun top(): UIViewController? {
        val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().flatMap { it.windows.filterIsInstance<UIWindow>() }
        var vc = (windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController
        while (true) vc = vc?.presentedViewController ?: return vc
    }

    fun show(title: String, message: String, button: String? = null, action: () -> Unit = {}) {
        val a = UIAlertController.alertControllerWithTitle(title, message, UIAlertControllerStyleAlert)
        a.addAction(UIAlertAction.actionWithTitle(if (button == null) "OK" else "Not now", UIAlertActionStyleCancel, null))
        button?.let { b -> a.addAction(UIAlertAction.actionWithTitle(b, UIAlertActionStyleDefault) { action() }) }
        top()?.presentViewController(a, animated = true, completion = null)
    }

    /** Opens a web page inside the app. */
    fun web(url: String) {
        val u = NSURL.URLWithString(url) ?: return
        top()?.presentViewController(SFSafariViewController(uRL = u), animated = true, completion = null)
    }
}
