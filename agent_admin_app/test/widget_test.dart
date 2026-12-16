import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:agent_admin_app/api/api_client.dart';
import 'package:agent_admin_app/auth/session.dart';
import 'package:agent_admin_app/main.dart';
import 'package:agent_admin_app/screens/admin_screen.dart';
import 'package:agent_admin_app/util/format.dart';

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
}
