import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

class ReportsScreen extends StatefulWidget {
  const ReportsScreen({super.key});

  @override
  State<ReportsScreen> createState() => _ReportsScreenState();
}

class _ReportsScreenState extends State<ReportsScreen> {
  bool _loading = true;
  Object? _error;

  Map<String, dynamic> _kpi = const {};
  List<Map<String, dynamic>> _par = const [];
  List<Map<String, dynamic>> _aging = const [];
  Map<String, dynamic> _efficiency = const {};
  List<Map<String, dynamic>> _leaderboard = const [];

  late DateTimeRange _range;

  @override
  void initState() {
    super.initState();
    final now = DateTime.now();
    _range = DateTimeRange(
      start: now.subtract(const Duration(days: 30)),
      end: now,
    );
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final api = Session.instance.api;
    final from = Fmt.isoDate(_range.start);
    final to = Fmt.isoDate(_range.end);
    try {
      final results = await Future.wait<Object?>([
        api.kpi(),
        api.par(),
        api.aging(),
        api.collectionEfficiency(from: from, to: to),
        api.agentLeaderboard(from: from, to: to),
      ]);
      if (!mounted) return;
      setState(() {
        _kpi = J.map(results[0]);
        _par = J.list(results[1]);
        _aging = J.list(results[2]);
        _efficiency = J.map(results[3]);
        _leaderboard = J.list(results[4]);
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

  Future<void> _pickRange() async {
    final now = DateTime.now();
    final picked = await showDateRangePicker(
      context: context,
      firstDate: DateTime(now.year - 3),
      lastDate: now.add(const Duration(days: 1)),
      initialDateRange: _range,
    );
    if (picked != null) {
      setState(() => _range = picked);
      _load();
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
            _rangeBar(),
            _kpiGrid(),
            const SizedBox(height: 8),
            _parTable(),
            _agingTable(),
            _efficiencyCard(),
            _leaderboardTable(),
          ],
        ),
      ),
    );
  }

  Widget _rangeBar() {
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Row(
        children: [
          const Icon(Icons.date_range),
          const SizedBox(width: 12),
          Text('${Fmt.isoDate(_range.start)} → ${Fmt.isoDate(_range.end)}'),
          const SizedBox(width: 16),
          OutlinedButton(
            onPressed: _pickRange,
            child: const Text('Change range'),
          ),
        ],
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
        final columns =
            constraints.maxWidth >= 1000 ? 5 : (constraints.maxWidth >= 640 ? 3 : 2);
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

  Widget _parTable() {
    return SectionCard(
      title: 'Portfolio at risk (PAR)',
      child: InfoTable(
        headers: const [
          'Currency',
          'Total outstanding',
          'Overdue 1',
          'Overdue 7',
          'Overdue 30',
          'PAR1 %',
          'PAR7 %',
          'PAR30 %',
        ],
        rows: [
          for (final r in _par)
            [
              J.str(r['currency'], '—'),
              Fmt.money(r['totalOutstanding']),
              Fmt.money(r['overdue1']),
              Fmt.money(r['overdue7']),
              Fmt.money(r['overdue30']),
              Fmt.percent(r['par1Percent']),
              Fmt.percent(r['par7Percent']),
              Fmt.percent(r['par30Percent']),
            ],
        ],
      ),
    );
  }

  Widget _agingTable() {
    return SectionCard(
      title: 'Aging',
      child: InfoTable(
        headers: const ['Bucket', 'Contracts', 'Balance'],
        rows: [
          for (final r in _aging)
            [
              J.str(r['bucket'], '—'),
              Fmt.int(r['contracts']),
              Fmt.money(r['balance']),
            ],
        ],
      ),
    );
  }

  Widget _efficiencyCard() {
    return SectionCard(
      title: 'Collection efficiency',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          KeyValue(label: 'From', value: Fmt.date(_efficiency['from'] ?? _range.start)),
          KeyValue(label: 'To', value: Fmt.date(_efficiency['to'] ?? _range.end)),
          KeyValue(label: 'Collected', value: Fmt.money(_efficiency['collected'])),
          KeyValue(label: 'Due', value: Fmt.money(_efficiency['due'])),
          KeyValue(
              label: 'Efficiency',
              value: Fmt.percent(_efficiency['efficiencyPercent'])),
        ],
      ),
    );
  }

  Widget _leaderboardTable() {
    return SectionCard(
      title: 'Agent leaderboard',
      child: InfoTable(
        headers: const ['Agent', 'Contracts', 'Collected'],
        rows: [
          for (final r in _leaderboard)
            [
              J.str(r['agentName'], J.str(r['agentId'], '—')),
              Fmt.int(r['contracts']),
              Fmt.money(r['collected']),
            ],
        ],
      ),
    );
  }
}
