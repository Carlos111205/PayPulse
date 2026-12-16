import 'package:flutter/material.dart';

import '../auth/session.dart';
import 'admin_screen.dart';
import 'audit_screen.dart';
import 'contracts_screen.dart';
import 'dashboard_screen.dart';
import 'fleet_screen.dart';
import 'payments_screen.dart';
import 'reports_screen.dart';

class _NavItem {
  const _NavItem(this.label, this.icon, this.selectedIcon, this.builder);
  final String label;
  final IconData icon;
  final IconData selectedIcon;
  final Widget Function() builder;
}

class HomeShell extends StatefulWidget {
  const HomeShell({super.key});

  @override
  State<HomeShell> createState() => _HomeShellState();
}

class _HomeShellState extends State<HomeShell> {
  int _index = 0;

  List<_NavItem> _items() {
    final session = Session.instance;
    final items = <_NavItem>[];
    if (session.canViewReports) {
      items.add(_NavItem('Dashboard', Icons.dashboard_outlined, Icons.dashboard,
          () => const DashboardScreen()));
    }
    if (session.isAdmin || session.role == 'FIELD_AGENT') {
      items.add(_NavItem('Contracts', Icons.description_outlined,
          Icons.description, () => const ContractsScreen()));
    }
    if (session.isAdmin) {
      items.add(_NavItem('Fleet', Icons.devices_other_outlined,
          Icons.devices_other, () => const FleetScreen()));
    }
    if (session.isAdmin || session.role == 'FIELD_AGENT') {
      items.add(_NavItem('Payments', Icons.payments_outlined, Icons.payments,
          () => const PaymentsScreen()));
    }
    if (session.canViewReports) {
      items.add(_NavItem('Reports', Icons.bar_chart_outlined, Icons.bar_chart,
          () => const ReportsScreen()));
    }
    if (session.isAdmin) {
      items.add(_NavItem('Admin', Icons.admin_panel_settings_outlined,
          Icons.admin_panel_settings, () => const AdminScreen()));
      items.add(_NavItem('Audit', Icons.history_outlined, Icons.history,
          () => const AuditScreen()));
    }
    if (items.isEmpty) {
      items.add(_NavItem('Contracts', Icons.description_outlined,
          Icons.description, () => const ContractsScreen()));
    }
    return items;
  }

  Future<void> _confirmLogout() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Sign out'),
        content: const Text('Do you want to sign out of the console?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Sign out'),
          ),
        ],
      ),
    );
    if (confirmed == true) {
      await Session.instance.logout();
    }
  }

  @override
  Widget build(BuildContext context) {
    final items = _items();
    final index = _index.clamp(0, items.length - 1);
    final session = Session.instance;
    final current = items[index];

    return LayoutBuilder(
      builder: (context, constraints) {
        final wide = constraints.maxWidth >= 900;
        final content = items[index].builder();

        final appBar = AppBar(
          title: Text(current.label),
          actions: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 8),
              child: Center(
                child: Chip(
                  visualDensity: VisualDensity.compact,
                  avatar: const Icon(Icons.person_outline, size: 16),
                  label: Text('${session.displayName} · ${session.roleLabel}'),
                ),
              ),
            ),
            IconButton(
              tooltip: 'Sign out',
              onPressed: _confirmLogout,
              icon: const Icon(Icons.logout),
            ),
          ],
        );

        if (wide) {
          return Scaffold(
            appBar: appBar,
            body: Row(
              children: [
                NavigationRail(
                  selectedIndex: index,
                  onDestinationSelected: (i) => setState(() => _index = i),
                  labelType: NavigationRailLabelType.all,
                  destinations: [
                    for (final item in items)
                      NavigationRailDestination(
                        icon: Icon(item.icon),
                        selectedIcon: Icon(item.selectedIcon),
                        label: Text(item.label),
                      ),
                  ],
                ),
                const VerticalDivider(width: 1),
                Expanded(child: content),
              ],
            ),
          );
        }

        return Scaffold(
          appBar: appBar,
          body: content,
          bottomNavigationBar: BottomNavigationBar(
            currentIndex: index,
            onTap: (i) => setState(() => _index = i),
            type: BottomNavigationBarType.fixed,
            items: [
              for (final item in items)
                BottomNavigationBarItem(
                  icon: Icon(item.icon),
                  activeIcon: Icon(item.selectedIcon),
                  label: item.label,
                ),
            ],
          ),
        );
      },
    );
  }
}
