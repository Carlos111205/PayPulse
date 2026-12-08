import 'dart:convert';

import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

class AuditScreen extends StatefulWidget {
  const AuditScreen({super.key});

  @override
  State<AuditScreen> createState() => _AuditScreenState();
}

class _AuditScreenState extends State<AuditScreen> {
  final _entityType = TextEditingController();
  final _entityId = TextEditingController();
  final _actorId = TextEditingController();

  bool _loading = true;
  Object? _error;
  List<Map<String, dynamic>> _rows = const [];
  int _page = 0;
  int _totalPages = 0;
  int _totalElements = 0;
  final int _size = 20;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _entityType.dispose();
    _entityId.dispose();
    _actorId.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await Session.instance.api.audit(
        entityType: _entityType.text.trim(),
        entityId: _entityId.text.trim(),
        actorId: _actorId.text.trim(),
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

  void _showDetail(Map<String, dynamic> row) {
    String pretty(dynamic v) {
      if (v == null) return '—';
      if (v is Map || v is List) {
        try {
          return const JsonEncoder.withIndent('  ').convert(v);
        } catch (_) {
          return v.toString();
        }
      }
      return v.toString();
    }

    showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Audit entry'),
        content: SizedBox(
          width: 520,
          child: SingleChildScrollView(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                KeyValue(label: 'Action', value: J.str(row['action'], '—')),
                KeyValue(label: 'Actor', value: J.str(row['actorType'], '—')),
                KeyValue(label: 'Actor id', value: J.str(row['actorId'], '—')),
                KeyValue(label: 'Entity', value: J.str(row['entityType'], '—')),
                KeyValue(label: 'Entity id', value: J.str(row['entityId'], '—')),
                KeyValue(label: 'Reason', value: J.str(row['reason'], '—')),
                KeyValue(
                    label: 'Request id', value: J.str(row['requestId'], '—')),
                KeyValue(
                    label: 'Created', value: Fmt.dateTime(row['createdAt'])),
                const SizedBox(height: 12),
                Text('Before',
                    style: Theme.of(context).textTheme.titleSmall),
                SelectableText(pretty(row['beforeState']),
                    style: const TextStyle(fontSize: 12)),
                const SizedBox(height: 12),
                Text('After', style: Theme.of(context).textTheme.titleSmall),
                SelectableText(pretty(row['afterState']),
                    style: const TextStyle(fontSize: 12)),
              ],
            ),
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Close'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.all(16),
          child: Wrap(
            spacing: 12,
            runSpacing: 12,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              SizedBox(
                width: 200,
                child: TextField(
                  controller: _entityType,
                  decoration: const InputDecoration(
                    labelText: 'Entity type',
                    isDense: true,
                  ),
                ),
              ),
              SizedBox(
                width: 200,
                child: TextField(
                  controller: _entityId,
                  decoration: const InputDecoration(
                    labelText: 'Entity id',
                    isDense: true,
                  ),
                ),
              ),
              SizedBox(
                width: 200,
                child: TextField(
                  controller: _actorId,
                  decoration: const InputDecoration(
                    labelText: 'Actor id',
                    isDense: true,
                  ),
                ),
              ),
              FilledButton.icon(
                onPressed: _search,
                icon: const Icon(Icons.search),
                label: const Text('Filter'),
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
            emptyMessage: 'No audit entries.',
            child: ListView(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              children: [
                SectionCard(
                  child: InfoTable(
                    headers: const [
                      'Action',
                      'Actor',
                      'Entity',
                      'Entity id',
                      'Reason',
                      'Created',
                    ],
                    rows: [
                      for (final r in _rows)
                        [
                          J.str(r['action'], '—'),
                          J.str(r['actorType'], '—'),
                          J.str(r['entityType'], '—'),
                          J.str(r['entityId'], '—'),
                          J.str(r['reason'], '—'),
                          Fmt.dateTime(r['createdAt']),
                        ],
                    ],
                    onRowTap: (i) => _showDetail(_rows[i]),
                  ),
                ),
                Padding(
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
                      Text(
                        'Page ${_page + 1} of ${_totalPages == 0 ? 1 : _totalPages} · $_totalElements total',
                        style: Theme.of(context).textTheme.bodyMedium,
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
