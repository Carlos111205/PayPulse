import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../api/api_config.dart';
import '../api/device_api_client.dart';
import '../api/models.dart';
import '../native/dpc_bridge.dart';
import '../native/trusted_clock.dart';
import 'local_event_log.dart';

/// Orchestrates the whole DPC lifecycle: enrollment, signed heartbeats, server
/// signature verification, command application and offline self-enforcement.
class DeviceController extends ChangeNotifier {
  DeviceController({DeviceApiClient? client})
      : _client = client ?? DeviceApiClient() {
    _bridge = _client.bridge;
  }

  static const String _kDeviceId = 'device.id';
  static const String _kContract = 'device.contractReference';
  static const String _kImei = 'device.imei';
  static const String _kLeaseJson = 'lease.json';
  static const String _kLeaseKid = 'lease.kid';
  static const String _kLeaseSignature = 'lease.signature';
  static const String _kServerKeys = 'server.keys';
  static const String _kSeenCommands = 'device.seenCommands';
  static const int _maxSeenCommands = 200;

  final DeviceApiClient _client;
  late final DpcBridge _bridge;

  SharedPreferences? _prefs;
  TrustedClock? _clock;
  LocalEventLog? _eventLog;
  Timer? _heartbeatTimer;
  Timer? _enforcementTimer;
  final List<String> _seenCommands = <String>[];

  // Lifecycle / UI state.
  bool ready = false;
  bool busy = false;
  String? lastError;
  String? notice;

  // Enrollment state.
  bool enrolled = false;
  String? deviceId;
  String? contractReference;
  String? imei;

  // Lease state.
  PolicyLease? lease;
  String? leaseJson;
  String? leaseKid;
  String? leaseSignature;
  DateTime? lastSyncAt;

  // Diagnostics.
  bool adminActive = false;
  bool deviceOwner = false;
  bool autoTimeEnabled = true;
  int? trustedNowMillis;
  int? serverEpochMillis;
  bool lockedOffline = false;

  bool get isLocked => lockedOffline || lease?.lockStatus == 'LOCKED';

  List<LocalEvent> events = <LocalEvent>[];
  int heartbeatIntervalMinutes = 15;

  String get baseUrl => _client.baseUrl;

  /// Load persisted state, wire the native callbacks and start the timers.
  Future<void> bootstrap() async {
    _prefs = await SharedPreferences.getInstance();
    _clock = TrustedClock(_bridge, _prefs!);
    _eventLog = LocalEventLog(_prefs!);
    events = _eventLog!.load();

    deviceId = _prefs!.getString(_kDeviceId);
    contractReference = _prefs!.getString(_kContract);
    imei = _prefs!.getString(_kImei);
    _client.deviceId = deviceId;

    final keysRaw = _prefs!.getString(_kServerKeys);
    if (keysRaw != null) {
      try {
        final decoded = jsonDecode(keysRaw) as Map<String, dynamic>;
        _client.serverKeys = decoded.map((k, v) => MapEntry(k, '$v'));
      } catch (_) {
        // ignore malformed cache
      }
    }

    leaseJson = _prefs!.getString(_kLeaseJson);
    leaseKid = _prefs!.getString(_kLeaseKid);
    leaseSignature = _prefs!.getString(_kLeaseSignature);
    final storedLeaseJson = leaseJson;
    if (storedLeaseJson != null && storedLeaseJson.isNotEmpty) {
      try {
        lease = PolicyLease.fromJson(jsonDecode(storedLeaseJson) as Map<String, dynamic>);
      } catch (_) {
        // ignore malformed cached lease
      }
    }

    _bridge.setHandler(_onNativeCall);
    adminActive = await _bridge.isDeviceAdminActive();
    deviceOwner = await _bridge.isDeviceOwner();
    autoTimeEnabled = await _bridge.isAutoTimeEnabled();

    final seen = _prefs!.getStringList(_kSeenCommands);
    if (seen != null) {
      _seenCommands
        ..clear()
        ..addAll(seen);
    }

    enrolled = deviceId != null;
    ready = true;
    notifyListeners();

    if (enrolled) {
      if (lease != null) heartbeatIntervalMinutes = lease!.heartbeatIntervalMinutes;
      await refreshClockReading();
      await evaluateEnforcement();
      _startTimers();
      unawaited(syncNow(silent: true));
    }
  }

  Future<dynamic> _onNativeCall(MethodCall call) async {
    switch (call.method) {
      case 'onRearm':
        await evaluateEnforcement();
        unawaited(syncNow(silent: true));
        break;
      case 'onAdminDisabledAttempt':
        await recordEvent(DeviceEventType.adminRemovedAttempt, <String, dynamic>{
          'source': 'device_admin_receiver',
        });
        adminActive = await _bridge.isDeviceAdminActive();
        notifyListeners();
        break;
    }
    return null;
  }

  /// Enroll this device: generate the hardware key, redeem the token, verify
  /// the signed lease, persist state and request device admin.
  Future<bool> enroll(String token) async {
    busy = true;
    lastError = null;
    notice = null;
    notifyListeners();
    try {
      final publicKey = await _bridge.generateKeyPair();
      if (publicKey == null) {
        throw ApiException('Could not generate the device key');
      }
      final attestation = await _bridge.getAttestationChain();

      final result = await _client.redeem(
        token: token.trim(),
        devicePublicKey: publicKey,
        attestationSummary:
            attestation == null ? 'attestation-unavailable' : 'attestation-available',
        fcmToken: 'dpc-local',
        osVersion: _osVersionLabel,
        dpcVersion: ApiConfig.dpcVersion,
      );
      await _client.fetchServerKeys();

      final leaseValid = await _client.verifyLease(
        kid: result.leaseKid,
        leaseJson: result.lease,
        leaseSignature: result.leaseSignature,
      );
      if (!leaseValid) {
        throw ApiException('The server lease signature could not be verified');
      }

      await _persistEnrollment(result);
      enrolled = true;

      await _bridge.requestDeviceAdmin();
      adminActive = await _bridge.isDeviceAdminActive();

      await refreshClockReading();
      _startTimers();
      notice = 'Device activated';
      return true;
    } on ApiException catch (e) {
      lastError = e.message;
      return false;
    } catch (e) {
      lastError = '$e';
      return false;
    } finally {
      busy = false;
      notifyListeners();
    }
  }

  Future<void> _persistEnrollment(EnrollmentResult result) async {
    deviceId = result.deviceId;
    contractReference = result.contractReference;
    imei = result.imei;
    leaseKid = result.leaseKid;
    leaseJson = result.lease;
    leaseSignature = result.leaseSignature;
    lease = PolicyLease.fromJson(jsonDecode(result.lease) as Map<String, dynamic>);
    heartbeatIntervalMinutes = lease!.heartbeatIntervalMinutes;
    _client.deviceId = deviceId;

    final prefs = _prefs!;
    await prefs.setString(_kDeviceId, result.deviceId);
    if (result.contractReference != null) {
      await prefs.setString(_kContract, result.contractReference!);
    }
    if (result.imei != null) {
      await prefs.setString(_kImei, result.imei!);
    }
    await _storeLease();
    await _storeServerKeys();
    await _clock!.updateAnchor(lease!.serverEpochMillis);
  }

  /// Send a signed heartbeat, verify the lease and commands, apply commands and
  /// re-evaluate enforcement.
  Future<bool> syncNow({bool silent = false}) async {
    if (!enrolled) return false;
    if (!silent) {
      busy = true;
      lastError = null;
      notifyListeners();
    }
    try {
      final telemetry = await _buildTelemetry();
      final response = await _client.heartbeat(telemetry);
      await _applyHeartbeat(response);
      lastSyncAt = DateTime.now();
      if (!silent) notice = 'Synced with server';
      return true;
    } catch (e) {
      lastError = '$e';
      return false;
    } finally {
      if (!silent) {
        busy = false;
        notifyListeners();
      }
    }
  }

  Future<Map<String, dynamic>> _buildTelemetry() async {
    final wall = await _bridge.getWallClockMillis();
    final elapsed = await _bridge.getElapsedRealtimeMillis();
    final boot = await _bridge.getBootCount();
    return <String, dynamic>{
      'osVersion': _osVersionLabel,
      'dpcVersion': ApiConfig.dpcVersion,
      'fcmToken': 'dpc-local',
      'wallClockMillis': wall,
      'elapsedRealtimeMillis': elapsed,
      'bootCount': boot,
      'simChanged': false,
      'debugEnabled': kDebugMode,
      'adminRemovalAttempt': !adminActive,
    };
  }

  Future<void> _applyHeartbeat(HeartbeatResponse response) async {
    // Verify before trusting: never persist or apply an unverified lease.
    final leaseValid = await _client.verifyLease(
      kid: response.kid,
      leaseJson: response.leaseJson,
      leaseSignature: response.leaseSignature,
    );
    if (!leaseValid) {
      await _logLocal('LEASE_SIGNATURE_INVALID', <String, dynamic>{'kid': response.kid});
      notifyListeners();
      return;
    }

    leaseKid = response.kid;
    leaseJson = response.leaseJson;
    leaseSignature = response.leaseSignature;
    lease = response.lease;
    serverEpochMillis = response.lease.serverEpochMillis;
    heartbeatIntervalMinutes = response.lease.heartbeatIntervalMinutes <= 0
        ? 15
        : response.lease.heartbeatIntervalMinutes;

    await _storeLease();
    await _storeServerKeys();
    await _clock!.updateAnchor(response.lease.serverEpochMillis);

    // Clock-tamper detection: compare wall clock with the server's trusted time.
    final wall = await _bridge.getWallClockMillis();
    final driftSeconds =
        ((wall - response.lease.serverEpochMillis).abs() ~/ 1000);
    if (driftSeconds > 300) {
      await recordEvent(DeviceEventType.clockTamper, <String, dynamic>{
        'driftSeconds': driftSeconds,
      });
    }

    await _handleCommands(response.commands);
    await refreshClockReading();
    await evaluateEnforcement();
    notifyListeners();
  }

  Future<void> _handleCommands(List<SignedCommand> commands) async {
    final nowMillis = await _clock!.trustedNowMillis();
    for (final command in commands) {
      if (command.commandId.isEmpty || _seenCommands.contains(command.commandId)) {
        await _logLocal('COMMAND_REPLAY_IGNORED', <String, dynamic>{
          'commandId': command.commandId,
          'type': command.type,
        });
        continue;
      }
      final expiresAt = DateTime.tryParse(command.expiresAt ?? '');
      if (expiresAt != null && expiresAt.millisecondsSinceEpoch <= nowMillis) {
        await _logLocal('COMMAND_EXPIRED_IGNORED', <String, dynamic>{
          'commandId': command.commandId,
          'type': command.type,
          'expiresAt': command.expiresAt,
        });
        continue;
      }
      final valid = await _client.verifyCommand(command);
      if (!valid) {
        await _logLocal('COMMAND_SIGNATURE_INVALID', <String, dynamic>{
          'commandId': command.commandId,
          'type': command.type,
        });
        continue;
      }
      await _recordSeenCommand(command.commandId);
      try {
        await _applyCommand(command);
        await _client.ackCommand(command.commandId);
      } catch (e) {
        await _logLocal('COMMAND_APPLY_FAILED', <String, dynamic>{
          'commandId': command.commandId,
          'type': command.type,
          'error': '$e',
        });
        try {
          await _client.failCommand(command.commandId);
        } catch (_) {
          // best-effort
        }
      }
    }
  }

  Future<void> _recordSeenCommand(String commandId) async {
    _seenCommands.add(commandId);
    while (_seenCommands.length > _maxSeenCommands) {
      _seenCommands.removeAt(0);
    }
    await _prefs?.setStringList(_kSeenCommands, _seenCommands);
  }

  Future<void> _applyCommand(SignedCommand command) async {
    switch (command.type) {
      case 'LOCK':
        await _enforceLock(reason: 'server-lock-command');
        break;
      case 'UNLOCK':
        lockedOffline = false;
        await _bridge.cancelLockAlarm();
        break;
      case 'PERMANENT_RELEASE':
        lockedOffline = false;
        await _bridge.releaseDeviceOwner();
        deviceOwner = await _bridge.isDeviceOwner();
        adminActive = await _bridge.isDeviceAdminActive();
        break;
      case 'POLICY_REFRESH':
        break;
      case 'WIPE':
        throw UnsupportedError('WIPE is not supported by the baseline DPC');
      default:
        throw UnsupportedError('Unknown command type: ${command.type}');
    }
  }

  /// Offline self-enforcement: if trusted time has passed the lease deadline
  /// (grace end / next due date) and the device is not permanently unlocked,
  /// engage the device lock locally.
  Future<void> evaluateEnforcement() async {
    final current = lease;
    if (current == null) {
      return;
    }
    if (current.isPermanentlyUnlocked) {
      lockedOffline = false;
      await _bridge.cancelLockAlarm();
      notifyListeners();
      return;
    }
    if (current.deviceId != null &&
        deviceId != null &&
        current.deviceId != deviceId) {
      await _logLocal('LEASE_DEVICE_MISMATCH', <String, dynamic>{
        'expected': deviceId,
        'actual': current.deviceId,
      });
      return;
    }
    final deadline = lockDeadline;
    if (deadline == null) {
      await _bridge.cancelLockAlarm();
      notifyListeners();
      return;
    }
    final now = await _clock!.trustedNowMillis();
    trustedNowMillis = now;
    if (now >= deadline.millisecondsSinceEpoch) {
      await _enforceLock(reason: 'lease-deadline');
    } else if (current.lockStatus == 'LOCKED') {
      await _enforceLock(reason: 'server-lease-locked');
    } else {
      lockedOffline = false;
      await _bridge.scheduleLockAlarm(
        triggerAtMillis: deadline.millisecondsSinceEpoch,
        message: _lockScreenMessage(),
      );
    }
    notifyListeners();
  }

  /// Launch the emergency dialer (`+263774664666`) — always permitted even when locked.
  Future<void> openEmergencyDialer() => _bridge.openDialer('+263774664666');

  /// Launch the phone dialer with the PayPulse support number.
  Future<void> callSupport() =>
      _bridge.openDialer(lease?.supportPhone ?? '+263774664666');

  /// The deadline after which the device must be locked (grace end, else next
  /// due date).
  DateTime? get lockDeadline {
    final current = lease;
    if (current == null) return null;
    final grace = current.graceUntilDate;
    if (grace != null) return grace.toUtc();
    final due = current.nextDueDateDate;
    if (due != null) return due.toUtc();
    return null;
  }

  Future<void> _enforceLock({required String reason}) async {
    if (lockedOffline) return;
    lockedOffline = true;
    try {
      await _bridge.lockNow(message: _lockScreenMessage());
    } catch (e) {
      await _logLocal('LOCK_FAILED', <String, dynamic>{'error': '$e'});
    }
    await recordEvent(DeviceEventType.offlineSelfLock, <String, dynamic>{
      'reason': reason,
    });
    notifyListeners();
  }

  String _lockScreenMessage() {
    final buffer = StringBuffer('PayPulse: this device payment is overdue. ');
    final ref = contractReference ?? lease?.contractReference;
    if (ref != null && ref.isNotEmpty) buffer.write('Contract $ref. ');
    final support = lease?.supportPhone;
    if (support != null && support.isNotEmpty) buffer.write('Pay or call $support.');
    return buffer.toString().trim();
  }

  /// Recompute the trusted clock reading for the diagnostics UI.
  Future<void> refreshClockReading() async {
    trustedNowMillis = await _clock!.trustedNowMillis();
    serverEpochMillis = lease?.serverEpochMillis ?? serverEpochMillis;
    notifyListeners();
  }

  /// Trigger a payment initiation for this device.
  Future<PaymentInitiation?> initiatePayment({
    num? amount,
    String? msisdn,
    String? email,
  }) async {
    lastError = null;
    try {
      return await _client.initiatePayment(
        amount: amount,
        payerMsisdn: msisdn,
        payerEmail: email,
      );
    } catch (e) {
      lastError = '$e';
      return null;
    } finally {
      notifyListeners();
    }
  }

  /// Record an event locally and attempt to report it to the server.
  Future<void> recordEvent(String type, Map<String, dynamic> payload) async {
    final event = LocalEvent(
      type: type,
      timestampMillis: DateTime.now().millisecondsSinceEpoch,
      payload: payload,
    );
    events = await _eventLog!.save(<LocalEvent>[event, ...events]);
    notifyListeners();
    try {
      await _client.reportEvent(type, <String, dynamic>{
        ...payload,
        'at': DateTime.now().toUtc().toIso8601String(),
      });
      event.reported = true;
      events = await _eventLog!.save(events);
    } catch (_) {
      // Keep it locally as unreported; it can be retried later.
    }
    notifyListeners();
  }

  Future<void> _logLocal(String type, Map<String, dynamic> payload) async {
    final event = LocalEvent(
      type: type,
      timestampMillis: DateTime.now().millisecondsSinceEpoch,
      payload: payload,
    );
    events = await _eventLog!.save(<LocalEvent>[event, ...events]);
    notifyListeners();
  }

  /// Re-request device admin (e.g. after the user revoked it).
  Future<void> requestDeviceAdmin() async {
    await _bridge.requestDeviceAdmin();
    adminActive = await _bridge.isDeviceAdminActive();
    notifyListeners();
  }

  Future<void> _storeLease() async {
    final prefs = _prefs!;
    final json = leaseJson;
    final kid = leaseKid;
    final sig = leaseSignature;
    if (json != null) await prefs.setString(_kLeaseJson, json);
    if (kid != null) await prefs.setString(_kLeaseKid, kid);
    if (sig != null) await prefs.setString(_kLeaseSignature, sig);
  }

  Future<void> _storeServerKeys() async {
    await _prefs!.setString(_kServerKeys, jsonEncode(_client.serverKeys));
  }

  void _startTimers() {
    _heartbeatTimer?.cancel();
    _enforcementTimer?.cancel();
    final minutes = heartbeatIntervalMinutes <= 0 ? 15 : heartbeatIntervalMinutes;
    _heartbeatTimer = Timer.periodic(
      Duration(minutes: minutes),
      (_) => unawaited(syncNow(silent: true)),
    );
    _enforcementTimer = Timer.periodic(
      const Duration(minutes: 1),
      (_) => unawaited(evaluateEnforcement()),
    );
  }

  String get _osVersionLabel {
    try {
      return Platform.operatingSystemVersion;
    } catch (_) {
      return 'Android';
    }
  }

  @override
  void dispose() {
    _heartbeatTimer?.cancel();
    _enforcementTimer?.cancel();
    _client.close();
    super.dispose();
  }
}
