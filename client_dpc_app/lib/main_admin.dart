import 'package:flutter/material.dart';

import 'screens/diagnostics_screen.dart';
import 'screens/enrollment_screen.dart';
import 'screens/events_screen.dart';
import 'screens/home_screen.dart';
import 'screens/pay_screen.dart';
import 'state/device_controller.dart';

/// Separate agent/provisioning flavor entrypoint (`flutter run -t lib/main_admin.dart`)
/// used by field agents during initial token provisioning and diagnostics.
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const PayPulseAdminApp());
}

class PayPulseAdminApp extends StatefulWidget {
  const PayPulseAdminApp({super.key});

  @override
  State<PayPulseAdminApp> createState() => _PayPulseAdminAppState();
}

class _PayPulseAdminAppState extends State<PayPulseAdminApp> {
  final DeviceController _controller = DeviceController();

  @override
  void initState() {
    super.initState();
    _controller.bootstrap();
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'PayPulse Agent Provisioning',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF0B6E4F)),
        useMaterial3: true,
      ),
      home: ListenableBuilder(
        listenable: _controller,
        builder: (context, _) {
          if (!_controller.ready) {
            return const Scaffold(
              body: Center(child: CircularProgressIndicator()),
            );
          }
          if (!_controller.enrolled) {
            return EnrollmentScreen(controller: _controller);
          }
          return HomeShell(controller: _controller);
        },
      ),
    );
  }
}

/// Legacy agent/device provisioning navigation shell.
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
                  child: const Text('Emergency +263774664666'),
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
          NavigationDestination(
              icon: Icon(Icons.home_outlined),
              selectedIcon: Icon(Icons.home),
              label: 'Home'),
          NavigationDestination(
              icon: Icon(Icons.payment_outlined),
              selectedIcon: Icon(Icons.payment),
              label: 'Pay'),
          NavigationDestination(
              icon: Icon(Icons.list_alt_outlined),
              selectedIcon: Icon(Icons.list_alt),
              label: 'Events'),
          NavigationDestination(
              icon: Icon(Icons.monitor_heart_outlined),
              selectedIcon: Icon(Icons.monitor_heart),
              label: 'Diagnostics'),
        ],
      ),
    );
  }
}
