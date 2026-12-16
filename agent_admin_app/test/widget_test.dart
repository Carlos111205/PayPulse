import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:agent_admin_app/api/api_client.dart';
import 'package:agent_admin_app/auth/session.dart';
import 'package:agent_admin_app/main.dart';
import 'package:agent_admin_app/screens/admin_screen.dart';
import 'package:agent_admin_app/screens/customer_portal_screen.dart';
import 'package:agent_admin_app/util/format.dart';
import 'package:agent_admin_app/widgets/customer_kyc_card.dart';

class _FakeCustomerApiClient extends ApiClient {
  _FakeCustomerApiClient(super.session, this.portfolioResponse);
  final Map<String, dynamic> portfolioResponse;
  String? lastClientPhone;
  String? lastClientDeviceId;

  @override
  Future<Map<String, dynamic>> clientAuth(
      String phoneNumber, String deviceId) async {
    lastClientPhone = phoneNumber;
    lastClientDeviceId = deviceId;
    return {
      'accessToken': 'jwt-web-client-1',
      'expiresInSeconds': 2592000,
      'customerId': 'ae2c1c77-2426-4545-ad26-a143540be211',
      'fullName': 'Carlos Chirenda',
      'phoneE164': phoneNumber,
      'contractId': '45fca6ef-d31d-4637-bfea-9a9276aa56a2',
      'deviceId': 'dev-1',
      'status': 'ACTIVE',
      'serverEpochMillis': 1700000000000,
    };
  }

  @override
  Future<Map<String, dynamic>> clientContractByPhone(String phoneE164) async =>
      {
        'contractId': '45fca6ef-d31d-4637-bfea-9a9276aa56a2',
        'contractReference': 'PP-PDZ7UT',
        'customerId': 'ae2c1c77-2426-4545-ad26-a143540be211',
        'customerName': 'Carlos Chirenda',
        'phoneE164': phoneE164,
        'deviceId': 'dev-1',
        'deviceModel': 'SM-A042F/DS',
        'manufacturer': 'Samsung',
        'imei1': '351234567890123',
        'currency': 'USD',
        'totalPrice': 240.00,
        'depositPaid': 20.00,
        'financedAmount': 220.00,
        'amountPaid': 120.00,
        'remainingBalance': 120.00,
        'installmentAmount': 10.00,
        'repaymentFrequency': 'WEEKLY',
        'remainingWeeks': 12,
        'nextDueDate': '2027-02-15T00:00:00Z',
        'status': 'ACTIVE',
        'lockStatus': 'ACTIVE',
        'installments': const [],
        'payments': const [],
      };

  @override
  Future<Map<String, dynamic>> customerPortfolio() async => portfolioResponse;

  @override
  Future<Map<String, dynamic>> customerKycTrace(String customerId) async => {
        'customerId': customerId,
        'fullName': 'Carlos Chirenda',
        'nationalIdNumber': '63-1234567A42',
        'phoneNumber': '0774664666',
        'residentialAddress': 'Harare, Zimbabwe',
        'guarantorName': 'Jane Chirenda',
        'guarantorPhone': '+263771112223',
        'idDocument': {
          'customerId': customerId,
          'hasIdDocument': true,
          'fileName': 'nat_id.pdf',
          'contentType': 'application/pdf',
          'sizeBytes': 1024,
          'sha256': 'abcd1234',
          'uploadedAt': '2026-12-16T09:00:00Z',
        },
        'contracts': [
          {
            'contractReference': 'PP-PDZ7UT',
            'imei1': '351234567890123',
            'serialNumber': 'SN-001',
            'lockStatus': 'ACTIVE',
            'latitude': -17.8252,
            'longitude': 31.0335,
          },
        ],
      };
}

void main() {
  testWidgets(
      'default login shows phone-only client view and 4-tap logo reveals staff login',
      (WidgetTester tester) async {
    SharedPreferences.setMockInitialValues({});
    await Session.instance.init();
    final fakeApi = _FakeCustomerApiClient(Session.instance, const {});
    Session.instance.api = fakeApi;

    await tester.pumpWidget(const PayPulseApp());
    await tester.pump();

    expect(find.text('PayPulse'), findsOneWidget);
    expect(find.text('Mobile Number'), findsOneWidget);
    expect(find.text('Make Payment'), findsOneWidget);
    expect(find.text('Staff'), findsNothing);
    expect(find.text('Work email'), findsNothing);
    expect(find.text('Sign in to PayPulse'), findsNothing);

    // 4-tap gesture on the PayPulse logo reveals Staff/Admin login
    final logo = find.byKey(const Key('paypulse_logo_trigger'));
    for (var i = 0; i < 4; i++) {
      await tester.tap(logo);
      await tester.pump(const Duration(milliseconds: 50));
    }
    await tester.pumpAndSettle();

    expect(find.text('Sign in to PayPulse'), findsOneWidget);
    expect(find.text('Work email'), findsOneWidget);
    expect(find.text('Password'), findsOneWidget);
    expect(find.text('Sign in'), findsOneWidget);

    // Can return cleanly back to client view
    await tester.tap(find.text('Back to client payment'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('client_make_payment_btn')), findsOneWidget);

    // Submitting client phone authenticates via /client/auth and opens dashboard
    await tester.enterText(
        find.byKey(const Key('client_phone_field')), '0774664666');
    await tester.tap(find.byKey(const Key('client_make_payment_btn')));
    await tester.pumpAndSettle();

    expect(fakeApi.lastClientPhone, '+263774664666');
    expect(fakeApi.lastClientDeviceId, startsWith('WEB-'));
    expect(find.byType(CustomerPortalScreen), findsOneWidget);
    expect(find.text('12 Weeks Remaining'), findsOneWidget);
    expect(find.text('120.00 USD'), findsOneWidget);
    expect(find.byKey(const Key('portal_make_payment_btn')), findsOneWidget);
  });

  test('Fmt helpers format money, percent, and dates safely', () {
    expect(Fmt.money(12.5, 'USD'), '12.50 USD');
    expect(Fmt.money(null, null), '—');
    expect(Fmt.money(null, 'USD'), '— USD');
    expect(Fmt.percent(15.234), '15.2%');
    expect(Fmt.int(42), '42');
    expect(Fmt.isoDate(DateTime.utc(2026, 12, 8)), '2026-12-08');
  });

  testWidgets('AdminScreen renders Users, Plans, Exchange rates and Outbox & Ops tabs',
      (WidgetTester tester) async {
    SharedPreferences.setMockInitialValues({});
    await Session.instance.init();
    Session.instance.api = ApiClient(Session.instance);

    await tester.pumpWidget(const MaterialApp(home: Scaffold(body: AdminScreen())));
    await tester.pump();

    expect(find.text('Users'), findsOneWidget);
    expect(find.text('Plans'), findsOneWidget);
    expect(find.text('Exchange rates'), findsOneWidget);
    expect(find.text('Outbox & Ops'), findsOneWidget);
  });

  testWidgets('CustomerPortalScreen renders portfolio and Pesepay checkout controls',
      (WidgetTester tester) async {
    SharedPreferences.setMockInitialValues({
      'accessToken': 'jwt-cust-1',
      'role': 'CUSTOMER',
      'fullName': 'Carlos Chirenda',
      'email': '0774664666',
    });
    await Session.instance.init();
    Session.instance.api = _FakeCustomerApiClient(Session.instance, {
      'customerId': 'ae2c1c77-2426-4545-ad26-a143540be211',
      'fullName': 'Carlos Chirenda',
      'phoneNumber': '0774664666',
      'contracts': [
        {
          'id': '45fca6ef-d31d-4637-bfea-9a9276aa56a2',
          'contractReference': 'PP-PDZ7UT',
          'status': 'PENDING_PROVISIONING',
          'currency': 'USD',
          'totalPrice': 230.00,
          'depositPaid': 20.00,
          'financedAmount': 210.00,
          'principalBalance': 210.00,
          'installmentAmount': 70.00,
          'repaymentFrequency': 'MONTHLY',
          'nextDueDate': '2027-02-15T00:00:00Z',
          'device': {
            'id': 'dev-1',
            'model': 'SM-A042F/DS',
            'manufacturer': 'Samsung',
            'imei': '351234567890123',
            'lockStatus': 'PENDING_PROVISIONING',
            'lockReason': null,
          },
          'installments': [
            {
              'installmentNumber': 1,
              'dueDate': '2027-02-15T00:00:00Z',
              'amount': 70.00,
              'amountPaid': 0.00,
              'status': 'PENDING',
            },
          ],
          'payments': [],
        },
      ],
    });

    await tester.pumpWidget(const PayPulseApp());
    await tester.pumpAndSettle();

    expect(find.byType(CustomerPortalScreen), findsOneWidget);
    expect(find.text('PayPulse Client Portal'), findsOneWidget);
    expect(find.text('Contract PP-PDZ7UT'), findsOneWidget);
    expect(find.byKey(const Key('portal_make_payment_btn')), findsOneWidget);
    expect(find.text('Make Payment'), findsOneWidget);
  });

  testWidgets('CustomerKycCard renders National ID trace, SHA-256, GPS, and upload action',
      (WidgetTester tester) async {
    SharedPreferences.setMockInitialValues({
      'accessToken': 'jwt-agent-1',
      'role': 'FIELD_AGENT',
      'fullName': 'Agent One',
      'email': 'agent1@paypulse.dev',
    });
    await Session.instance.init();
    Session.instance.api = _FakeCustomerApiClient(Session.instance, {});

    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: CustomerKycCard(
              customerId: 'ae2c1c77-2426-4545-ad26-a143540be211',
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Client Identity & Fraud Trace'), findsOneWidget);
    expect(find.text('63-1234567A42'), findsOneWidget);
    expect(find.text('abcd1234'), findsOneWidget);
    expect(find.text('351234567890123'), findsOneWidget);
    expect(find.text('Replace National ID'), findsOneWidget);
  });
}
