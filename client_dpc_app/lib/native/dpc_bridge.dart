import 'dart:convert';

import 'package:flutter/services.dart';

/// Thin Dart wrapper over the native Android MethodChannel
/// `com.paypulse.dpc/bridge`.
///
/// Exposes the hardware-backed Keystore, the device-policy primitives and the
/// trusted-clock building blocks implemented in Kotlin.
class DpcBridge {
  DpcBridge({MethodChannel? channel, MethodChannel? deviceControlChannel})
      : _channel = channel ?? const MethodChannel('com.paypulse.dpc/bridge'),
        _deviceControlChannel = deviceControlChannel ??
            const MethodChannel('com.paypulse.dpc/device_control');

  final MethodChannel _channel;
  final MethodChannel _deviceControlChannel;

  /// Register a handler for native-initiated calls (`onRearm`,
  /// `onAdminDisabledAttempt`).
  void setHandler(Future<dynamic> Function(MethodCall call) handler) {
    _channel.setMethodCallHandler(handler);
  }

  /// Generate (or reuse) the hardware-backed P-256 keypair; returns the public
  /// key as X.509 PEM.
  Future<String?> generateKeyPair() =>
      _channel.invokeMethod<String>('generateKeyPair');

  /// Return the device public key as X.509 PEM (null if not yet generated).
  Future<String?> getPublicKeyPem() =>
      _channel.invokeMethod<String>('getPublicKeyPem');

  /// Sign UTF-8 [text] with the hardware key; returns a base64 DER signature.
  Future<String> signUtf8(String text) async {
    final signature = await _channel.invokeMethod<String>('sign', <String, dynamic>{
      'data': base64.encode(utf8.encode(text)),
    });
    if (signature == null) {
      throw StateError('Native sign returned no signature');
    }
    return signature;
  }

  /// Verify a base64 DER signature over UTF-8 [text] with a PEM public key.
  Future<bool> verifyUtf8({
    required String publicKeyPem,
    required String text,
    required String signatureBase64,
  }) async {
    final result = await _channel.invokeMethod<bool>('verify', <String, dynamic>{
      'publicKeyPem': publicKeyPem,
      'data': base64.encode(utf8.encode(text)),
      'signature': signatureBase64,
    });
    return result ?? false;
  }

  /// Best-effort hardware attestation chain (base64 JSON array, or null).
  Future<String?> getAttestationChain() =>
      _channel.invokeMethod<String>('getAttestationChain');

  Future<bool> isDeviceAdminActive() async =>
      (await _channel.invokeMethod<bool>('isDeviceAdminActive')) ?? false;

  Future<bool> isDeviceOwner() async =>
      (await _channel.invokeMethod<bool>('isDeviceOwner')) ?? false;

  /// Open the OS "activate device admin" confirmation screen.
  Future<void> requestDeviceAdmin() =>
      _channel.invokeMethod<void>('requestDeviceAdmin');

  /// Lock the device immediately, optionally updating the lock-screen message.
  Future<void> lockNow({String? message}) => _channel.invokeMethod<void>(
        'lockNow',
        <String, dynamic>{'message': message},
      );

  /// Schedule an exact alarm at [triggerAtMillis] to enforce offline lock.
  Future<void> scheduleLockAlarm({
    required int triggerAtMillis,
    String? message,
  }) =>
      _channel.invokeMethod<void>(
        'scheduleLockAlarm',
        <String, dynamic>{
          'triggerAtMillis': triggerAtMillis,
          'message': message,
        },
      );

  /// Cancel any armed offline lock alarm.
  Future<void> cancelLockAlarm() =>
      _channel.invokeMethod<void>('cancelLockAlarm');

  /// Permanently release policies and device-owner status on settlement.
  Future<void> releaseDeviceOwner() =>
      _channel.invokeMethod<void>('releaseDeviceOwner');

  /// Open the phone dialer pre-filled with [number] (e.g. emergency or support).
  Future<void> openDialer(String number) => _channel.invokeMethod<void>(
        'openDialer',
        <String, dynamic>{'number': number},
      );

  Future<int> getElapsedRealtimeMillis() async =>
      (await _channel.invokeMethod<int>('getElapsedRealtimeMillis')) ?? 0;

  Future<int> getWallClockMillis() async =>
      (await _channel.invokeMethod<int>('getWallClockMillis')) ??
      DateTime.now().millisecondsSinceEpoch;

  Future<int> getBootCount() async =>
      (await _channel.invokeMethod<int>('getBootCount')) ?? 0;

  Future<bool> isAutoTimeEnabled() async =>
      (await _channel.invokeMethod<bool>('isAutoTimeEnabled')) ?? true;

  // ---------------------------------------------------------------------------
  // Native Device Policy Controller (`com.paypulse.dpc/device_control`)
  // ---------------------------------------------------------------------------

  Future<bool> enforceActivePolicies() async {
    try {
      final ok = (await _deviceControlChannel
              .invokeMethod<bool>('enforceActivePolicies')) ??
          false;
      if (!ok) {
        await _deviceControlChannel.invokeMethod<bool>('requestDeviceAdmin');
      }
      return ok;
    } on MissingPluginException {
      return false;
    }
  }

  Future<bool> setUninstallBlocked(bool blocked) async {
    try {
      return (await _deviceControlChannel.invokeMethod<bool>(
            'setUninstallBlocked',
            <String, dynamic>{'blocked': blocked},
          )) ??
          false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<bool> startKioskLock({String? message}) async {
    try {
      return (await _deviceControlChannel.invokeMethod<bool>(
            'startKioskLock',
            <String, dynamic>{'message': message},
          )) ??
          false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<bool> stopKioskLock() async {
    try {
      return (await _deviceControlChannel.invokeMethod<bool>('stopKioskLock')) ??
          false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<bool> completeContractAndRelease() async {
    try {
      return (await _deviceControlChannel
              .invokeMethod<bool>('completeContractAndRelease')) ??
          false;
    } on MissingPluginException {
      await releaseDeviceOwner();
      return true;
    }
  }

  Future<String?> getHardwareDeviceId() async {
    try {
      return await _deviceControlChannel
          .invokeMethod<String>('getHardwareDeviceId');
    } on MissingPluginException {
      return null;
    }
  }

  Future<Map<String, dynamic>?> syncEncryptedTimestamp({
    required int serverEpochMillis,
    int? nextDueEpochMillis,
  }) async {
    try {
      final raw = await _deviceControlChannel.invokeMethod<dynamic>(
        'syncEncryptedTimestamp',
        <String, dynamic>{
          'serverEpochMillis': serverEpochMillis,
          'nextDueEpochMillis': ?nextDueEpochMillis,
        },
      );
      if (raw is Map) {
        return raw.map((k, v) => MapEntry('$k', v));
      }
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  Future<Map<String, dynamic>?> getEncryptedTimestamp() async {
    try {
      final raw = await _deviceControlChannel
          .invokeMethod<dynamic>('getEncryptedTimestamp');
      if (raw is Map) {
        return raw.map((k, v) => MapEntry('$k', v));
      }
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  Future<bool> openDeviceControlEmergencyDialer(
      {String number = '+263774664666'}) async {
    try {
      return (await _deviceControlChannel.invokeMethod<bool>(
            'openEmergencyDialer',
            <String, dynamic>{'number': number},
          )) ??
          true;
    } on MissingPluginException {
      await openDialer(number);
      return true;
    }
  }
}
