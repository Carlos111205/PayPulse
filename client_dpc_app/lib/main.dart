import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'screens/client_dashboard_screen.dart';
import 'screens/contract_completed_screen.dart';
import 'screens/diagnostics_screen.dart';
import 'screens/enrollment_screen.dart';
import 'screens/events_screen.dart';
import 'screens/home_screen.dart';
import 'screens/login_screen.dart';
import 'screens/overdue_lock_screen.dart';
import 'screens/pay_screen.dart';
import 'state/client_state.dart';
import 'state/device_controller.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const ProviderScope(child: PayPulseApp()));
}

class PayPulseApp extends ConsumerStatefulWidget {
  const PayPulseApp({super.key});

  @override
  ConsumerState<PayPulseApp> createState() => _PayPulseAppState();
}

class _PayPulseAppState extends ConsumerState<PayPulseApp> {
  final DeviceController _legacyController = DeviceController();
  bool _agentEnrollmentMode = false;

  @override
  void initState() {
    super.initState();
    Future.microtask(() async {
      await ref.read(clientStateProvider.notifier).bootstrap();
      await _legacyController.bootstrap();
    });
  }

  @override
  void dispose() {
    _legacyController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final clientState = ref.watch(clientStateProvider);

    return MaterialApp(
      title: 'PayPulse',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF0B57D0)),
        useMaterial3: true,
      ),
      home: _buildHome(clientState),
    );
  }

  Widget _buildHome(ClientState clientState) {
    if (_agentEnrollmentMode) {
      return ListenableBuilder(
        listenable: _legacyController,
        builder: (context, _) {
          if (!_legacyController.ready) {
            return const Scaffold(
              body: Center(child: CircularProgressIndicator()),
            );
          }
          if (!_legacyController.enrolled) {
            return EnrollmentScreen(controller: _legacyController);
          }
          return HomeShell(controller: _legacyController);
        },
      );
    }

    if (!clientState.initialized) {
      return const Scaffold(
        body: Center(child: CircularProgressIndicator()),
      );
    }

    if (!clientState.isAuthenticated) {
      return LoginScreen(
        onOpenTokenEnrollment: () =>
            setState(() => _agentEnrollmentMode = true),
      );
    }

    switch (clientState.effectiveStatus) {
      case 'COMPLETED':
        return const ContractCompletedScreen();
      case 'OVERDUE':
        return const OverdueLockScreen();
      default:
        return const ClientDashboardScreen();
    }
  }
}

/// Bottom-navigation shell holding the four customer-facing sections.
class HomeShell extends StatefulWidget {
  const HomeShell({super.key, required this.controller});

  final DeviceController controller;

  @override
  State<HomeShell> createState() => _HomeShellState();
}

class _HomeShellState extends State<HomeShell> {
  int _index = 0;

  @override
  Widget build(BuildContext context) {
    final titles = <String>['PayPulse', 'Pay', 'Events', 'Diagnostics'];
    final pages = <Widget>[
      HomeScreen(
        controller: widget.controller,
        onOpenPay: () => setState(() => _index = 1),
      ),
      PayScreen(controller: widget.controller),
      EventsScreen(controller: widget.controller),
      DiagnosticsScreen(controller: widget.controller),
    ];
    final locked = widget.controller.isLocked;
    return Scaffold(
      appBar: AppBar(
        title: Text(titles[_index]),
        actions: [
          if (locked)
            TextButton.icon(
              onPressed: widget.controller.openEmergencyDialer,
              icon: const Icon(Icons.emergency, color: Colors.red),
              label: const Text('SOS', style: TextStyle(color: Colors.red)),
            ),
        ],
      ),
      body: Column(
        children: [
          if (locked && _index != 1)
            MaterialBanner(
              backgroundColor: Theme.of(context).colorScheme.errorContainer,
              leading: const Icon(Icons.lock),
              content: const Text(
                'Device locked due to overdue payment. Emergency calls and payments remain enabled.',
              ),
              actions: <Widget>[
                TextButton(
                  onPressed: widget.controller.openEmergencyDialer,
                  child: const Text('Emergency 999'),
                ),
                FilledButton(
                  onPressed: () => setState(() => _index = 1),
                  child: const Text('Pay now'),
                ),
              ],
            ),
          Expanded(child: IndexedStack(index: _index, children: pages)),
        ],
      ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _index,
        onDestinationSelected: (value) => setState(() => _index = value),
        destinations: const <NavigationDestination>[
          NavigationDestination(icon: Icon(Icons.home_outlined), selectedIcon: Icon(Icons.home), label: 'Home'),
          NavigationDestination(icon: Icon(Icons.payment_outlined), selectedIcon: Icon(Icons.payment), label: 'Pay'),
          NavigationDestination(icon: Icon(Icons.list_alt_outlined), selectedIcon: Icon(Icons.list_alt), label: 'Events'),
          NavigationDestination(icon: Icon(Icons.monitor_heart_outlined), selectedIcon: Icon(Icons.monitor_heart), label: 'Diagnostics'),
        ],
      ),
    );
  }
}
