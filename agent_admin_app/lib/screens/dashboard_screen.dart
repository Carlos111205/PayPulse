import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

class DashboardScreen extends StatefulWidget {
  const DashboardScreen({super.key});

  @override
  State<DashboardScreen> createState() => _DashboardScreenState();
}

class _DashboardScreenState extends State<DashboardScreen> {
  bool _loading = true;
  Object? _error;
  Map<String, dynamic> _kpi = const {};

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final api = Session.instance.api;
      final data = await api.kpi();
      if (!mounted) return;
      setState(() {
        _kpi = data;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e;
        _loading = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AsyncView(
      loading: _loading,
      error: _error,
      onRetry: _load,
      child: RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            _kpiGrid(),
            const SizedBox(height: 8),
            _currencyCard(
              'Collections today',
              Icons.savings_outlined,
              _kpi['collectionsToday'],
            ),
            _currencyCard(
              'Outstanding by currency',
              Icons.account_balance_wallet_outlined,
              _kpi['outstandingByCurrency'],
            ),
          ],
        ),
      ),
    );
  }

  Widget _kpiGrid() {
    final items = <List<Object?>>[
      ['Active devices', Fmt.int(_kpi['activeDevices']), Icons.smartphone],
      ['Locked devices', Fmt.int(_kpi['lockedDevices']), Icons.lock_outline],
      ['Live contracts', Fmt.int(_kpi['liveContracts']), Icons.description_outlined],
      ['Overdue contracts', Fmt.int(_kpi['overdueContracts']), Icons.warning_amber],
      ['Overdue rate', Fmt.percent(_kpi['overdueRatePercent']), Icons.percent],
    ];
    return LayoutBuilder(
      builder: (context, constraints) {
        final columns = constraints.maxWidth >= 1000
            ? 5
            : constraints.maxWidth >= 640
                ? 3
                : 2;
        final width = (constraints.maxWidth - (columns - 1) * 16) / columns;
        return Wrap(
          spacing: 16,
          runSpacing: 16,
          children: [
            for (final item in items)
              SizedBox(
                width: width,
                child: KpiCard(
                  label: item[0] as String,
                  value: item[1] as String,
                  icon: item[2] as IconData,
                ),
              ),
          ],
        );
      },
    );
  }

  Widget _currencyCard(String title, IconData icon, dynamic raw) {
    final rows = J.list(raw);
    return SectionCard(
      title: title,
      child: rows.isEmpty
          ? Text(
              'No data.',
              style: Theme.of(context).textTheme.bodyMedium,
            )
          : Column(
              children: [
                for (final row in rows)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 6),
                    child: Row(
                      children: [
                        Icon(icon, size: 18),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(J.str(row['currency'], '—'),
                              style: Theme.of(context).textTheme.titleSmall),
                        ),
                        Text(
                          Fmt.money(row['amount'], J.strOrNull(row['currency'])),
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                      ],
                    ),
                  ),
              ],
            ),
    );
  }
}
