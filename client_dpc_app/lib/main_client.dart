import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'screens/client_dashboard_screen.dart';
import 'screens/client_login_screen.dart';
import 'screens/contract_completed_screen.dart';
import 'screens/overdue_lock_screen.dart';
import 'state/client_state.dart';

/// Client-only application entrypoint (`flutter run -t lib/main_client.dart`).
/// Mounts strictly client routes (`/login`, `/dashboard`, `/lock`, `/completed`)
/// with zero admin, agent, or provisioning screens reachable.
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const ProviderScope(child: ClientOnlyApp()));
}

class ClientRoutes {
  ClientRoutes._();

  static const String login = '/login';
  static const String dashboard = '/dashboard';
  static const String lock = '/lock';
  static const String completed = '/completed';

  static Map<String, WidgetBuilder> get builders => <String, WidgetBuilder>{
        login: (_) => const ClientLoginScreen(),
        dashboard: (_) => const ClientDashboardScreen(),
        lock: (_) => const OverdueLockScreen(),
        completed: (_) => const ContractCompletedScreen(),
      };
}

class ClientOnlyApp extends ConsumerStatefulWidget {
  const ClientOnlyApp({super.key});

  @override
  ConsumerState<ClientOnlyApp> createState() => _ClientOnlyAppState();
}

class _ClientOnlyAppState extends ConsumerState<ClientOnlyApp> {
  @override
  void initState() {
    super.initState();
    Future.microtask(() => ref.read(clientStateProvider.notifier).bootstrap());
  }

  @override
  Widget build(BuildContext context) {
    final clientState = ref.watch(clientStateProvider);

    return MaterialApp(
      title: 'My Device Plan',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF0B57D0)),
        useMaterial3: true,
      ),
      routes: ClientRoutes.builders,
      home: _resolveHome(clientState),
      onUnknownRoute: (_) => MaterialPageRoute<void>(
        builder: (_) => _resolveHome(ref.read(clientStateProvider)),
      ),
    );
  }

  Widget _resolveHome(ClientState clientState) {
    if (!clientState.initialized) {
      return const Scaffold(
        body: Center(child: CircularProgressIndicator()),
      );
    }
    if (!clientState.isAuthenticated) {
      return const ClientLoginScreen();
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
