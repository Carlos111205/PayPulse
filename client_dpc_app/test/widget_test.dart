import 'package:client_dpc_app/api/device_api_client.dart';
import 'package:client_dpc_app/main_admin.dart';
import 'package:client_dpc_app/native/dpc_bridge.dart';
import 'package:client_dpc_app/screens/enrollment_screen.dart';
import 'package:client_dpc_app/state/device_controller.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _FakeBridge extends DpcBridge {
  @override
  void setHandler(Future<dynamic> Function(MethodCall call) handler) {}

  @override
  Future<bool> isDeviceAdminActive() async => true;

  @override
  Future<bool> isDeviceOwner() async => false;

  @override
  Future<bool> isAutoTimeEnabled() async => true;

  @override
  Future<int> getWallClockMillis() async => 1700000000000;

  @override
  Future<int> getElapsedRealtimeMillis() async => 1000;

  @override
  Future<int> getBootCount() async => 1;

  @override
  Future<void> openDialer(String number) async {}
}

void main() {
  testWidgets('renders activation screen when device is not enrolled', (tester) async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final controller = DeviceController(client: DeviceApiClient(bridge: _FakeBridge()));
    addTearDown(controller.dispose);
    await controller.bootstrap();

    await tester.pumpWidget(MaterialApp(home: EnrollmentScreen(controller: controller)));
    await tester.pump();

    expect(find.text('Activate this device'), findsOneWidget);
    expect(find.text('Activate device'), findsOneWidget);
  });

  testWidgets('locked HomeShell always exposes emergency call and pay path', (tester) async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final controller = DeviceController(client: DeviceApiClient(bridge: _FakeBridge()));
    addTearDown(controller.dispose);
    controller.ready = true;
    controller.enrolled = true;
    controller.adminActive = true;
    controller.lockedOffline = true;

    await tester.pumpWidget(MaterialApp(home: HomeShell(controller: controller)));
    await tester.pump();

    expect(find.text('Emergency +263774664666'), findsWidgets);
    expect(find.text('Pay now'), findsOneWidget);
    expect(find.text('LOCKED (offline)'), findsOneWidget);
  });
}
