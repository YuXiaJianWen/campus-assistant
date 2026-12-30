import UIKit
import Capacitor

class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        // 先交给 Capacitor 的 scene 代理处理启动时的 URL / Universal Link，它会在
        // bridge viewDidAppear 之前把通知暂存起来。
        SceneDelegateProxy.shared.scene(scene, willConnectTo: session, options: connectionOptions)

        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = CampusBridgeViewController()
        self.window = window
        window.makeKeyAndVisible()
    }

    func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
        SceneDelegateProxy.shared.scene(scene, openURLContexts: URLContexts)
    }

    func scene(_ scene: UIScene, continue userActivity: NSUserActivity) {
        SceneDelegateProxy.shared.scene(scene, continue: userActivity)
    }
}
