import 'dart:convert';

import 'package:client_dpc_app/api/device_api_client.dart';
import 'package:client_dpc_app/api/models.dart';
import 'package:client_dpc_app/native/dpc_bridge.dart';
import 'package:client_dpc_app/state/device_controller.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _TestBridge extends DpcBridge {
  bool admin = true;
  bool owner = false;
  int wall = 1700000500000;
  int elapsed = 5000;
  int boot = 1;
  int lockCalls = 0;
  int releaseCalls = 0;
  int alarmCalls = 0;
  int cancelAlarmCalls = 0;
  String? lastDialed;

  @override
  void setHandler(Future<dynamic> Function(MethodCall call) handler) {}

  @override
  Future<bool> isDeviceAdminActive() async => admin;

  @override
  Future<bool> isDeviceOwner() async => owner;

  @override
  Future<bool> isAutoTimeEnabled() async => true;

  @override
  Future<int> getWallClockMillis() async => wall;

  @override
  Future<int> getElapsedRealtimeMillis() async => elapsed;

  @override
  Future<int> getBootCount() async => boot;

  @override
  Future<void> lockNow({String? message}) async {
    lockCalls++;
  }

  @override
  Future<void> scheduleLockAlarm({required int triggerAtMillis, String? message}) async {
    alarmCalls++;
  }

  @override
  Future<void> cancelLockAlarm() async {
    cancelAlarmCalls++;
  }

  @override
  Future<void> releaseDeviceOwner() async {
    releaseCalls++;
  }

  @override
  Future<void> openDialer(String number) async {
    lastDialed = number;
  }

  @override
  Future<bool> verifyUtf8({
    required String publicKeyPem,
    required String text,
    required String signatureBase64,
  }) async =>
      signatureBase64 == 'valid-sig';
}

class _TestApiClient extends DeviceApiClient {
  _TestApiClient(DpcBridge bridge) : super(bridge: bridge);

  final List<String> acked = <String>[];
  HeartbeatResponse? nextHeartbeat;

  @override
  Future<HeartbeatResponse> heartbeat(Map<String, dynamic> telemetry) async =>
      nextHeartbeat!;

  @override
  Future<void> ackCommand(String commandId) async {
    acked.add(commandId);
  }

  @override
  Future<void> reportEvent(String type, Map<String, dynamic> payload) async {}
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('enforces offline lock when trusted time passes deadline', () async {
    final pastDeadline = DateTime.fromMillisecondsSinceEpoch(1700000400000, isUtc: true);
    final leaseMap = <String, dynamic>{
      'v': 1,
      'deviceId': 'dev-1',
      'contractReference': 'PP-ABC234',
      'lockStatus': 'ACTIVE',
      'nextDueDate': pastDeadline.toIso8601String(),
      'serverEpochMillis': 1700000500000,
      'heartbeatIntervalMinutes': 15,
      'maxOfflineDays': 5,
      'allowEmergencyCalls': true,
      'supportPhone': '+263242000000',
    };
    SharedPreferences.setMockInitialValues(<String, Object>{
      'device.id': 'dev-1',
      'device.contractReference': 'PP-ABC234',
      'lease.json': jsonEncode(leaseMap),
      'lease.kid': 'pp-1',
      'lease.signature': 'valid-sig',
    });

    final bridge = _TestBridge();
    final client = _TestApiClient(bridge);
    final controller = DeviceController(client: client);
    addTearDown(controller.dispose);
    await controller.bootstrap();
    await Future<void>.delayed(Duration.zero);

    expect(controller.isLocked, isTrue);
    expect(bridge.lockCalls, 1);

    await controller.openEmergencyDialer();
    expect(bridge.lastDialed, '+263774664666');
  });

  test('ignores expired and replayed commands while applying valid release', () async {
    final futureDue = DateTime.fromMillisecondsSinceEpoch(1700090000000, isUtc: true);
    final leaseMap = <String, dynamic>{
      'v': 1,
      'deviceId': 'dev-1',
      'contractReference': 'PP-ABC234',
      'lockStatus': 'UNLOCKED_PERMANENT',
      'nextDueDate': futureDue.toIso8601String(),
      'serverEpochMillis': 1700000500000,
      'heartbeatIntervalMinutes': 15,
      'maxOfflineDays': 5,
      'allowEmergencyCalls': true,
    };
    final leaseJson = jsonEncode(leaseMap);

    SharedPreferences.setMockInitialValues(<String, Object>{
      'device.id': 'dev-1',
      'device.seenCommands': <String>['cmd-already-seen'],
      'server.keys': jsonEncode(<String, String>{'pp-1': 'PEM'}),
    });

    final bridge = _TestBridge();
    final client = _TestApiClient(bridge);
    client.serverKeys = <String, String>{'pp-1': 'PEM'};

    final controller = DeviceController(client: client);
    addTearDown(controller.dispose);
    await controller.bootstrap();
    await Future<void>.delayed(Duration.zero);

    client.nextHeartbeat = HeartbeatResponse(
      kid: 'pp-1',
      lease: PolicyLease.fromJson(leaseMap),
      leaseJson: leaseJson,
      leaseSignature: 'valid-sig',
      commands: <SignedCommand>[
        const SignedCommand(
          kid: 'pp-1',
          commandId: 'cmd-already-seen',
          type: 'LOCK',
          signature: 'valid-sig',
        ),
        SignedCommand(
          kid: 'pp-1',
          commandId: 'cmd-expired',
          type: 'LOCK',
          expiresAt: DateTime.fromMillisecondsSinceEpoch(1700000100000, isUtc: true)
              .toIso8601String(),
          signature: 'valid-sig',
        ),
        SignedCommand(
          kid: 'pp-1',
          commandId: 'cmd-release',
          type: 'PERMANENT_RELEASE',
          expiresAt: DateTime.fromMillisecondsSinceEpoch(1700090000000, isUtc: true)
              .toIso8601String(),
          signature: 'valid-sig',
        ),
      ],
    );

    final ok = await controller.syncNow();
    expect(ok, isTrue);
    expect(bridge.lockCalls, 0);
    expect(bridge.releaseCalls, 1);
    expect(client.acked, <String>['cmd-release']);
    expect(controller.isLocked, isFalse);

    // Second delivery of the same commandId must be ignored as a replay.
    final ok2 = await controller.syncNow();
    expect(ok2, isTrue);
    expect(bridge.releaseCalls, 1);
  });
}
