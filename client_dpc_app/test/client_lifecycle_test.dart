import 'dart:convert';

import 'package:client_dpc_app/api/device_api_client.dart';
import 'package:client_dpc_app/api/models.dart';
import 'package:client_dpc_app/main_client.dart';
import 'package:client_dpc_app/native/dpc_bridge.dart';
import 'package:client_dpc_app/screens/client_dashboard_screen.dart';
import 'package:client_dpc_app/screens/client_login_screen.dart';
import 'package:client_dpc_app/screens/contract_completed_screen.dart';
import 'package:client_dpc_app/screens/overdue_lock_screen.dart';
import 'package:client_dpc_app/state/client_state.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _SpyDpcBridge extends DpcBridge {
  bool policiesEnforced = false;
  bool? uninstallBlocked;
  int startKioskCalls = 0;
  int stopKioskCalls = 0;
  int releaseCalls = 0;
  String? lastKioskMessage;
  String? lastDialedEmergency;
  int? syncedServerEpochMs;
  int? syncedNextDueMs;
  Map<String, dynamic>? encryptedClockState;

  @override
  Future<String?> getHardwareDeviceId() async => 'HW-ANDROID-9988';

  @override
  Future<bool> enforceActivePolicies() async {
    policiesEnforced = true;
    return true;
  }

  @override
  Future<bool> setUninstallBlocked(bool blocked) async {
    uninstallBlocked = blocked;
    return true;
  }

  @override
  Future<bool> startKioskLock({String? message}) async {
    startKioskCalls++;
    lastKioskMessage = message;
    return true;
  }

  @override
  Future<bool> stopKioskLock() async {
    stopKioskCalls++;
    return true;
  }

  @override
  Future<bool> completeContractAndRelease() async {
    releaseCalls++;
    return true;
  }

  @override
  Future<Map<String, dynamic>?> syncEncryptedTimestamp({
    required int serverEpochMillis,
    int? nextDueEpochMillis,
  }) async {
    syncedServerEpochMs = serverEpochMillis;
    syncedNextDueMs = nextDueEpochMillis;
    encryptedClockState = <String, dynamic>{
      'serverEpochMillis': serverEpochMillis,
      'trustedEpochMillis': serverEpochMillis,
      'nextDueEpochMillis': nextDueEpochMillis,
      'isOverdue': nextDueEpochMillis != null &&
          nextDueEpochMillis > 0 &&
          serverEpochMillis > nextDueEpochMillis,
      'clockTampered': false,
    };
    return encryptedClockState;
  }

  @override
  Future<Map<String, dynamic>?> getEncryptedTimestamp() async =>
      encryptedClockState;

  @override
  Future<int> getWallClockMillis() async => 1700000000000;

  @override
  Future<int> getElapsedRealtimeMillis() async => 5000;

  @override
  Future<int> getBootCount() async => 1;

  @override
  Future<bool> openDeviceControlEmergencyDialer({String number = '999'}) async {
    lastDialedEmergency = number;
    return true;
  }
}

Map<String, dynamic> _contractJson({
  required String status,
  required double remainingBalance,
  required int remainingWeeks,
  required double amountPaid,
  double totalPrice = 240.0,
  int serverEpochMillis = 1700000000000,
  String? nextDueIso,
  String? overdueIso,
}) =>
    <String, dynamic>{
      'contractId': 'contract-1',
      'contractReference': 'PP-2026-001',
      'customerId': 'cust-1',
      'customerName': 'Tariro Moyo',
      'phoneE164': '+263771234567',
      'deviceId': 'dev-1',
      'deviceModel': 'Samsung A05',
      'manufacturer': 'Samsung',
      'imei1': '351234567890123',
      'currency': 'USD',
      'totalPrice': totalPrice,
      'depositPaid': 40.0,
      'financedAmount': 200.0,
      'amountPaid': amountPaid,
      'remainingBalance': remainingBalance,
      'installmentAmount': 10.0,
      'repaymentFrequency': 'WEEKLY',
      'totalInstallments': 20,
      'paidInstallments': 20 - remainingWeeks,
      'remainingWeeks': remainingWeeks,
      'nextDueDate': nextDueIso ?? '2026-12-23T10:00:00Z',
      'overdueAt': overdueIso ?? '2026-12-24T10:00:00Z',
      'gracePeriodHours': 24,
      'status': status,
      'rawStatus': status,
      'lockStatus': status == 'OVERDUE' ? 'LOCKED' : 'ACTIVE',
      'uninstallAllowed': status == 'COMPLETED',
      'serverEpochMillis': serverEpochMillis,
      'installments': <Map<String, dynamic>>[],
      'payments': <Map<String, dynamic>>[],
    };

void main() {
  test('normalizeZimbabwePhone converts local and international inputs', () {
    expect(normalizeZimbabwePhone('077 123 4567'), '+263771234567');
    expect(normalizeZimbabwePhone('+263771234567'), '+263771234567');
    expect(normalizeZimbabwePhone('263781234567'), '+263781234567');
    expect(normalizeZimbabwePhone('771234567'), '+263771234567');
    expect(normalizeZimbabwePhone('12345'), isNull);
  });

  testWidgets('phone-only login renders ClientDashboardScreen with contract metrics',
      (tester) async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final bridge = _SpyDpcBridge();
    final mockHttp = MockClient((req) async {
      if (req.url.path == '/api/v1/client/auth') {
        final body = jsonDecode(req.body) as Map<String, dynamic>;
        expect(body['phoneNumber'], '+263771234567');
        expect(body['deviceId'], 'HW-ANDROID-9988');
        return http.Response(
          jsonEncode(<String, dynamic>{
            'accessToken': 'jwt-client-1',
            'expiresInSeconds': 2592000,
            'customerId': 'cust-1',
            'fullName': 'Tariro Moyo',
            'phoneE164': '+263771234567',
            'contractId': 'contract-1',
            'deviceId': 'dev-1',
            'status': 'ACTIVE',
            'serverEpochMillis': 1700000000000,
          }),
          200,
        );
      }
      if (req.url.path.startsWith('/api/v1/client/contract/')) {
        expect(req.headers['Authorization'], 'Bearer jwt-client-1');
        return http.Response(
          jsonEncode(_contractJson(
            status: 'ACTIVE',
            remainingBalance: 120.0,
            remainingWeeks: 12,
            amountPaid: 120.0,
          )),
          200,
        );
      }
      return http.Response('{}', 404);
    });

    final api = DeviceApiClient(bridge: bridge, httpClient: mockHttp);
    final notifier = ClientStateNotifier(bridge: bridge, api: api);
    await notifier.bootstrap();

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          dpcBridgeProvider.overrideWithValue(bridge),
          deviceApiClientProvider.overrideWithValue(api),
          clientStateProvider.overrideWith((_) => notifier),
        ],
        child: MaterialApp(
          home: Consumer(
            builder: (context, ref, _) {
              final s = ref.watch(clientStateProvider);
              if (!s.isAuthenticated) return const ClientLoginScreen();
              if (s.effectiveStatus == 'OVERDUE') {
                return const OverdueLockScreen();
              }
              if (s.effectiveStatus == 'COMPLETED') {
                return const ContractCompletedScreen();
              }
              return const ClientDashboardScreen();
            },
          ),
        ),
      ),
    );
    await tester.pump();

    await tester.enterText(
        find.byKey(const Key('client_phone_field')), '077 123 4567');
    await tester.tap(find.byKey(const Key('client_login_button')));
    await tester.pumpAndSettle();

    expect(find.byType(ClientDashboardScreen), findsOneWidget);
    expect(find.text('USD 120.00'), findsOneWidget);
    expect(find.text('12 Weeks Remaining'), findsOneWidget);
    expect(find.byKey(const Key('make_payment_cta')), findsOneWidget);
    expect(bridge.policiesEnforced, isTrue);
    expect(bridge.uninstallBlocked, isTrue);
    expect(bridge.syncedServerEpochMs, 1700000000000);
  });

  testWidgets(
      'overdue payment triggers OverdueLockScreen, kiosk lock, and unlocks on payment confirmation',
      (tester) async {
    var serverStatus = 'OVERDUE';
    var balance = 60.0;
    var weeks = 6;
    var paid = 180.0;
    var paymentStatus = 'PENDING';

    SharedPreferences.setMockInitialValues(<String, Object>{
      'client.session': jsonEncode(<String, dynamic>{
        'accessToken': 'jwt-overdue',
        'expiresInSeconds': 2592000,
        'customerId': 'cust-1',
        'fullName': 'Tariro Moyo',
        'phoneE164': '+263771234567',
        'contractId': 'contract-1',
        'deviceId': 'dev-1',
        'status': 'OVERDUE',
        'serverEpochMillis': 1700000000000,
      }),
    });

    final bridge = _SpyDpcBridge();
    final mockHttp = MockClient((req) async {
      if (req.url.path.startsWith('/api/v1/client/contract/')) {
        return http.Response(
          jsonEncode(_contractJson(
            status: serverStatus,
            remainingBalance: balance,
            remainingWeeks: weeks,
            amountPaid: paid,
          )),
          200,
        );
      }
      if (req.url.path == '/api/v1/client/payments/initiate') {
        return http.Response(
          jsonEncode(<String, dynamic>{
            'paymentId': 'pay-1',
            'reference': 'REF-1',
            'status': 'PENDING',
            'instructions': 'Enter your EcoCash PIN on phone',
          }),
          201,
        );
      }
      if (req.url.path == '/api/v1/client/payments/pay-1/status') {
        return http.Response(
          jsonEncode(<String, dynamic>{
            'paymentId': 'pay-1',
            'reference': 'REF-1',
            'status': paymentStatus,
            'contractStatus': 'ACTIVE',
            'lockStatus': 'ACTIVE',
            'principalBalance': balance,
          }),
          200,
        );
      }
      return http.Response('{}', 404);
    });

    final api = DeviceApiClient(bridge: bridge, httpClient: mockHttp);
    final notifier = ClientStateNotifier(bridge: bridge, api: api);
    await notifier.bootstrap();

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          clientStateProvider.overrideWith((_) => notifier),
        ],
        child: MaterialApp(
          home: Consumer(
            builder: (context, ref, _) {
              final s = ref.watch(clientStateProvider);
              if (s.effectiveStatus == 'OVERDUE') {
                return const OverdueLockScreen();
              }
              return const ClientDashboardScreen();
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byType(OverdueLockScreen), findsOneWidget);
    expect(
      find.text(
          'Payment Overdue. Please complete your weekly installment to unlock and continue using your phone.'),
      findsOneWidget,
    );
    expect(find.byKey(const Key('pay_now_unlock_button')), findsOneWidget);
    expect(bridge.startKioskCalls, greaterThan(0));

    // Emergency +263774664666 action works from lock screen
    final emergBtn = find.byKey(const Key('emergency_call_button'));
    await tester.ensureVisible(emergBtn);
    await tester.tap(emergBtn);
    await tester.pump();
    expect(bridge.lastDialedEmergency, '+263774664666');

    // Initiate weekly payment and verify real-time status transition -> unlock
    await notifier.initiateWeeklyPayment();
    await tester.pump();
    expect(find.text('Pending PIN prompt on your phone'), findsOneWidget);

    serverStatus = 'ACTIVE';
    balance = 50.0;
    weeks = 5;
    paid = 190.0;
    paymentStatus = 'PAID';

    await notifier.checkActivePaymentStatus('pay-1');
    await tester.pumpAndSettle();

    expect(find.byType(ClientDashboardScreen), findsOneWidget);
    expect(bridge.stopKioskCalls, greaterThan(0));
    expect(find.text('Balance Updated'), findsOneWidget);
    notifier.resetPaymentFlow();
  });

  testWidgets(
      'completed contract disables payments, releases Device Owner, and shows ContractCompletedScreen',
      (tester) async {
    SharedPreferences.setMockInitialValues(<String, Object>{
      'client.session': jsonEncode(<String, dynamic>{
        'accessToken': 'jwt-done',
        'expiresInSeconds': 2592000,
        'customerId': 'cust-1',
        'fullName': 'Tariro Moyo',
        'phoneE164': '+263771234567',
        'contractId': 'contract-1',
        'deviceId': 'dev-1',
        'status': 'COMPLETED',
        'serverEpochMillis': 1700000000000,
      }),
    });

    final bridge = _SpyDpcBridge();
    final mockHttp = MockClient((req) async {
      if (req.url.path.startsWith('/api/v1/client/contract/')) {
        return http.Response(
          jsonEncode(_contractJson(
            status: 'COMPLETED',
            remainingBalance: 0.0,
            remainingWeeks: 0,
            amountPaid: 240.0,
          )),
          200,
        );
      }
      return http.Response('{}', 404);
    });

    final api = DeviceApiClient(bridge: bridge, httpClient: mockHttp);
    final notifier = ClientStateNotifier(bridge: bridge, api: api);
    await notifier.bootstrap();

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          clientStateProvider.overrideWith((_) => notifier),
        ],
        child: MaterialApp(
          home: Consumer(
            builder: (context, ref, _) {
              final s = ref.watch(clientStateProvider);
              if (s.effectiveStatus == 'COMPLETED') {
                return const ContractCompletedScreen();
              }
              return const ClientDashboardScreen();
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byType(ContractCompletedScreen), findsOneWidget);
    expect(find.text('Contract Paid in Full'), findsOneWidget);
    expect(bridge.releaseCalls, greaterThanOrEqualTo(1));
    final disabledBtn = tester.widget<FilledButton>(
      find.byKey(const Key('completed_disabled_payment_btn')),
    );
    expect(disabledBtn.onPressed, isNull);
  });

  test('offline clock tamper triggers OVERDUE lock when encrypted clock exceeds due deadline',
      () async {
    SharedPreferences.setMockInitialValues(<String, Object>{
      'client.session': jsonEncode(<String, dynamic>{
        'accessToken': 'jwt-offline',
        'expiresInSeconds': 2592000,
        'customerId': 'cust-1',
        'fullName': 'Tariro Moyo',
        'phoneE164': '+263771234567',
        'contractId': 'contract-1',
        'deviceId': 'dev-1',
        'status': 'ACTIVE',
        'serverEpochMillis': 1700000000000,
      }),
      'client.contract': jsonEncode(_contractJson(
        status: 'ACTIVE',
        remainingBalance: 100.0,
        remainingWeeks: 10,
        amountPaid: 140.0,
        overdueIso: '2023-11-15T00:00:00Z',
      )),
    });

    final bridge = _SpyDpcBridge()
      ..encryptedClockState = <String, dynamic>{
        'serverEpochMillis': 1700000000000,
        'trustedEpochMillis': 1700090000000, // Past 2023-11-15T00:00:00Z
        'nextDueEpochMillis': 1700006400000,
        'isOverdue': true,
        'clockTampered': true,
      };
    final mockHttp = MockClient((_) async => http.Response('offline', 503));
    final api = DeviceApiClient(bridge: bridge, httpClient: mockHttp);
    final notifier = ClientStateNotifier(bridge: bridge, api: api);
    await notifier.bootstrap();

    expect(notifier.state.effectiveStatus, 'OVERDUE');
    expect(notifier.state.clockTamperDetected, isTrue);
    expect(bridge.startKioskCalls, greaterThan(0));
  });

  testWidgets('ClientOnlyApp exposes only client routes and neutral error without admin hints',
      (tester) async {
    expect(
      ClientRoutes.builders.keys.toSet(),
      equals(<String>{'/login', '/dashboard', '/lock', '/completed'}),
    );

    SharedPreferences.setMockInitialValues(<String, Object>{});
    final bridge = _SpyDpcBridge();
    final mockHttp = MockClient((req) async {
      if (req.url.path == '/api/v1/client/auth') {
        return http.Response(
          jsonEncode(<String, dynamic>{
            'detail': 'No active plan found for this number. Please check the number or contact support.',
          }),
          401,
        );
      }
      return http.Response('{}', 404);
    });

    final api = DeviceApiClient(bridge: bridge, httpClient: mockHttp);
    final notifier = ClientStateNotifier(bridge: bridge, api: api);
    await notifier.bootstrap();

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          dpcBridgeProvider.overrideWithValue(bridge),
          deviceApiClientProvider.overrideWithValue(api),
          clientStateProvider.overrideWith((_) => notifier),
        ],
        child: const MaterialApp(home: ClientLoginScreen()),
      ),
    );
    await tester.pump();

    expect(find.text('My Device Plan'), findsOneWidget);
    expect(find.text('View My Balance'), findsOneWidget);
    expect(find.textContaining('Admin'), findsNothing);
    expect(find.textContaining('Staff'), findsNothing);
    expect(find.textContaining('Agent activation'), findsNothing);

    await tester.enterText(
        find.byKey(const Key('client_phone_field')), '0770000099');
    await tester.tap(find.byKey(const Key('client_login_button')));
    await tester.pumpAndSettle();

    expect(
      find.text(
          'No active plan found for this number. Please check the number or contact support.'),
      findsOneWidget,
    );
  });
}
