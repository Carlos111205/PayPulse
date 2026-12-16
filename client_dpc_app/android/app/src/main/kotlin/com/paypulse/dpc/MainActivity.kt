package com.paypulse.dpc

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

/**
 * Entry Activity for the PayPulse DPC. Registers both the legacy keystore/lease
 * bridge (`com.paypulse.dpc/bridge`) and the Device Policy Controller channel
 * (`com.paypulse.dpc/device_control`).
 */
class MainActivity : FlutterActivity() {

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        DpcPlugin(this).register(flutterEngine)
        DpcMethodChannelHandler(this) { this }.register(flutterEngine)
    }
}
