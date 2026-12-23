import 'package:flutter/services.dart';

const MethodChannel _channel = MethodChannel('com.paypulse.manager/device_actions');

/// Coordinates native Android uninstall protection for financed client devices.
class DeviceProtection {
  DeviceProtection._();

  static Future<bool> enforceClientProtection() async {
    try {
      return (await _channel.invokeMethod<bool>('enforceClientProtection')) ??
          false;
    } on MissingPluginException {
      return false;
    }
  }

  static Future<bool> releaseClientProtection() async {
    try {
      return (await _channel.invokeMethod<bool>('releaseClientProtection')) ??
          true;
    } on MissingPluginException {
      return true;
    }
  }
}
