package com.paypulse.dpc

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

/**
 * Flutter entry-point Activity.
 *
 * Registers the native [DpcPlugin] (MethodChannel `com.paypulse.dpc/bridge`)
 * which exposes the hardware-backed Keystore, the DevicePolicyController and
 * trusted-clock primitives to the Dart layer.
 */
class MainActivity : FlutterActivity() {

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        DpcPlugin(this).register(flutterEngine)
    }
}
