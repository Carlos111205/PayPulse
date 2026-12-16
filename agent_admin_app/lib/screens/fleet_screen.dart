import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';
import 'fleet_detail_screen.dart';

const List<String> _statusOptions = [
  'PENDING_PROVISIONING',
  'ACTIVE',
  'WARNING',
  'LOCKED',
  'UNLOCKED_PERMANENT',
  'CLOSED',
  'DEFAULTED',
];

class FleetScreen extends StatefulWidget {
  const FleetScreen({super.key});

  @override
  State<FleetScreen> createState() => _FleetScreenState();
}

class _FleetScreenState extends State<FleetScreen> {
  final _q = TextEditingController();
  String? _status;
  int _page = 0;
  final int _size = 20;

  bool _loading = true;
  Object? _error;
  List<Map<String, dynamic>> _rows = const [];
  int _totalPages = 0;
  int _totalElements = 0;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _q.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await Session.instance.api.fleet(
        q: _q.text.trim(),
        status: _status,
        page: _page,
        size: _size,
      );
      if (!mounted) return;
      setState(() {
        _rows = J.list(page['content']);
        _totalPages = J.intg(page['totalPages']);
        _totalElements = J.intg(page['totalElements']);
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

  void _search() {
    _page = 0;
    _load();
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: [
              Expanded(
                child: TextField(
                  controller: _q,
                  onSubmitted: (_) => _search(),
                  decoration: const InputDecoration(
                    labelText: 'Search (q)',
                    hintText: 'Reference, customer, IMEI…',
                    prefixIcon: Icon(Icons.search),
                    isDense: true,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              SizedBox(
                width: 170,
                child: DropdownButtonFormField<String?>(
                  initialValue: _status,
                  isExpanded: true,
                  decoration: const InputDecoration(
                    labelText: 'Status',
                    isDense: true,
                  ),
                  items: [
                    const DropdownMenuItem(value: null, child: Text('All')),
                    for (final s in _statusOptions)
                      DropdownMenuItem(value: s, child: Text(s)),
                  ],
                  onChanged: (v) {
                    setState(() => _status = v);
                    _search();
                  },
                ),
              ),
              const SizedBox(width: 12),
              FilledButton.icon(
                onPressed: _search,
                icon: const Icon(Icons.search),
                label: const Text('Search'),
              ),
            ],
          ),
        ),
        Expanded(
          child: AsyncView(
            loading: _loading,
            error: _error,
            onRetry: _load,
            isEmpty: _rows.isEmpty,
            emptyMessage: 'No fleet records match your filters.',
            child: ListView(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              children: [
                SectionCard(
                  child: InfoTable(
                    headers: const [
                      'Reference',
                      'Customer',
                      'Status',
                      'Lock',
                      'Balance',
                      'Next due',
                      'Device',
                      'Agent',
                    ],
                    rows: [
                      for (final row in _rows)
                        [
                          J.str(row['contractReference'], '—'),
                          J.str(row['customerName'], '—'),
                          J.str(row['status'], '—'),
                          J.str(row['lockStatus'], '—'),
                          Fmt.money(row['principalBalance'],
                              J.strOrNull(row['currency'])),
                          Fmt.date(row['nextDueDate']),
                          J.str(row['deviceModel'], J.str(row['imei1'], '—')),
                          J.str(row['agentName'], '—'),
                        ],
                    ],
                    onRowTap: (i) => _openDetail(_rows[i]),
                  ),
                ),
                _pager(),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _pager() {
    final pageLabel = _totalPages == 0
        ? 'No pages'
        : 'Page ${_page + 1} of $_totalPages';
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        children: [
          OutlinedButton.icon(
            onPressed: _page > 0
                ? () {
                    setState(() => _page--);
                    _load();
                  }
                : null,
            icon: const Icon(Icons.chevron_left),
            label: const Text('Prev'),
          ),
          const SizedBox(width: 12),
          OutlinedButton.icon(
            onPressed: (_page + 1) < _totalPages
                ? () {
                    setState(() => _page++);
                    _load();
                  }
                : null,
            icon: const Icon(Icons.chevron_right),
            label: const Text('Next'),
          ),
          const SizedBox(width: 16),
          Text('$pageLabel · $_totalElements total',
              style: Theme.of(context).textTheme.bodyMedium),
        ],
      ),
    );
  }

  void _openDetail(Map<String, dynamic> row) {
    final contractId = J.strOrNull(row['contractId']);
    if (contractId == null) {
      showMessage(context, 'This record has no contract id.', error: true);
      return;
    }
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => FleetDetailScreen(
          contractId: contractId,
          reference: J.strOrNull(row['contractReference']),
        ),
      ),
    );
  }
}
