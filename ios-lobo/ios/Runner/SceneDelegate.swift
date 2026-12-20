// Matilha Intercom — Lobo iPhone.
// © 2026 Malthers — MIT.

import Flutter
import UIKit

class SceneDelegate: FlutterSceneDelegate {
  private let matilhaNative = MatilhaNative()

  override func scene(
    _ scene: UIScene,
    willConnectTo session: UISceneSession,
    options connectionOptions: UIScene.ConnectionOptions
  ) {
    super.scene(scene, willConnectTo: session, options: connectionOptions)
    if let controller = window?.rootViewController as? FlutterViewController {
      matilhaNative.register(messenger: controller.binaryMessenger)
    }
  }
}
