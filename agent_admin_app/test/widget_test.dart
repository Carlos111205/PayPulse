import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:agent_admin_app/api/api_client.dart';
import 'package:agent_admin_app/auth/session.dart';
import 'package:agent_admin_app/main.dart';
import 'package:agent_admin_app/screens/admin_screen.dart';
import 'package:agent_admin_app/screens/customer_portal_screen.dart';
import 'package:agent_admin_app/util/format.dart';

class _FakeCustomerApiClient extends ApiClient {
  _FakeCustomerApiClient(super.session, this.portfolioResponse);
  final Map<String, dynamic> portfolioResponse;

  @override
  Future<Map<String, dynamic>> customerPortfolio() async => portfolioResponse;
}

void main() {
  testWidgets('shows the login screen when there is no stored session',
      (WidgetTester tester) async {
    SharedPreferences.setMockInitialValues({});
    await Session.instance.init();
    Session.instance.api = ApiClient(Session.instance);

    await tester.pumpWidget(const PayPulseApp());
    await tester.pump();

    expect(find.text('Sign in to PayPulse'), findsOneWidget);
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.text('Work email'), findsOneWidget);
    expect(find.text('Password'), findsOneWidget);

    await tester.tap(find.text('Client'));
    await tester.pump();

    expect(find.text('Client Sign in'), findsOneWidget);
    expect(find.text('National ID'), findsOneWidget);
    expect(find.text('Phone number'), findsOneWidget);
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
    expect(find.text('Pay with Pesepay'), findsOneWidget);
  });
}
