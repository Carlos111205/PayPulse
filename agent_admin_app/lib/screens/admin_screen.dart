import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

const List<String> _roles = ['ADMIN', 'FIELD_AGENT', 'FINANCE_OFFICER'];
const List<String> _currencies = ['USD', 'ZIG'];
const List<String> _frequencies = ['MONTHLY', 'WEEKLY', 'BIWEEKLY', 'DAILY'];

class AdminScreen extends StatelessWidget {
  const AdminScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return DefaultTabController(
      length: 4,
      child: Column(
        children: [
          const TabBar(
            isScrollable: true,
            tabs: [
              Tab(text: 'Users', icon: Icon(Icons.people_outline)),
              Tab(text: 'Plans', icon: Icon(Icons.assignment_outlined)),
              Tab(text: 'Exchange rates', icon: Icon(Icons.currency_exchange)),
              Tab(text: 'Outbox & Ops', icon: Icon(Icons.outbox_outlined)),
            ],
          ),
          const Expanded(
            child: TabBarView(
              children: [
                _UsersTab(),
                _PlansTab(),
                _RatesTab(),
                _OutboxOpsTab(),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

// -----------------------------------------------------------------------------
// Users
// -----------------------------------------------------------------------------

class _UsersTab extends StatefulWidget {
  const _UsersTab();

  @override
  State<_UsersTab> createState() => _UsersTabState();
}

class _UsersTabState extends State<_UsersTab> {
  bool _loading = true;
  Object? _error;
  List<Map<String, dynamic>> _users = const [];
  int _page = 0;
  int _totalPages = 0;
  final int _size = 20;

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
      final page =
          await Session.instance.api.users(page: _page, size: _size);
      if (!mounted) return;
      setState(() {
        _users = J.list(page['content']);
        _totalPages = J.intg(page['totalPages']);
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

  Future<void> _create() async {
    final values = await _showCreateUserDialog(context);
    if (values == null) return;
    try {
      await Session.instance.api.createUser(values);
      if (!mounted) return;
      showMessage(context, 'User created.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _changeRole(Map<String, dynamic> user) async {
    final values = await _showChangeRoleDialog(context, J.str(user['role']));
    if (values == null) return;
    try {
      await Session.instance.api.changeUserRole(
          J.str(user['id']), values.role, values.reason);
      if (!mounted) return;
      showMessage(context, 'Role updated.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _toggleActive(Map<String, dynamic> user) async {
    final current = J.boolean(user['active']);
    final reasonController = TextEditingController();
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(current ? 'Deactivate user' : 'Activate user'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text('Change active status for ${J.str(user['email'], '')}?'),
            const SizedBox(height: 12),
            TextField(
              controller: reasonController,
              decoration: const InputDecoration(labelText: 'Reason (optional)'),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Confirm'),
          ),
        ],
      ),
    );
    final reason = reasonController.text.trim();
    if (confirmed != true) return;
    try {
      await Session.instance.api
          .setUserActive(J.str(user['id']), !current, reason);
      if (!mounted) return;
      showMessage(context, 'User updated.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AsyncView(
      loading: _loading,
      error: _error,
      onRetry: _load,
      isEmpty: _users.isEmpty,
      emptyMessage: 'No users.',
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                FilledButton.icon(
                  onPressed: _create,
                  icon: const Icon(Icons.person_add_alt),
                  label: const Text('Create user'),
                ),
                const Spacer(),
                _Pager(
                  page: _page,
                  totalPages: _totalPages,
                  onPrev: _page > 0
                      ? () {
                          setState(() => _page--);
                          _load();
                        }
                      : null,
                  onNext: (_page + 1) < _totalPages
                      ? () {
                          setState(() => _page++);
                          _load();
                        }
                      : null,
                ),
              ],
            ),
          ),
          Expanded(
            child: ListView.builder(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: _users.length,
              itemBuilder: (context, i) {
                final user = _users[i];
                final active = J.boolean(user['active']);
                return Card(
                  child: ListTile(
                    title: Text(J.str(user['fullName'], '—')),
                    subtitle: Text(
                        '${J.str(user['email'], '')} · ${J.str(user['role'], '')}'),
                    leading: CircleAvatar(
                      child: Text(_initial(J.str(user['fullName'], ''))),
                    ),
                    trailing: Wrap(
                      crossAxisAlignment: WrapCrossAlignment.center,
                      spacing: 8,
                      children: [
                        Chip(
                          visualDensity: VisualDensity.compact,
                          label: Text(active ? 'active' : 'inactive'),
                          backgroundColor: active
                              ? Colors.green.withValues(alpha: 0.15)
                              : Colors.red.withValues(alpha: 0.15),
                        ),
                        IconButton(
                          tooltip: 'Change role',
                          onPressed: () => _changeRole(user),
                          icon: const Icon(Icons.swap_horiz),
                        ),
                        IconButton(
                          tooltip: active ? 'Deactivate' : 'Activate',
                          onPressed: () => _toggleActive(user),
                          icon: Icon(active
                              ? Icons.toggle_on
                              : Icons.toggle_off_outlined),
                        ),
                      ],
                    ),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

Future<Map<String, dynamic>?> _showCreateUserDialog(BuildContext context) {
  final formKey = GlobalKey<FormState>();
  final fullName = TextEditingController();
  final email = TextEditingController();
  final phone = TextEditingController();
  final password = TextEditingController();
  String role = 'FIELD_AGENT';
  return showDialog<Map<String, dynamic>>(
    context: context,
    builder: (context) => AlertDialog(
      title: const Text('Create user'),
      content: SingleChildScrollView(
        child: Form(
          key: formKey,
          child: StatefulBuilder(
            builder: (context, setDialogState) => Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextFormField(
                  controller: fullName,
                  decoration: const InputDecoration(labelText: 'Full name *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: email,
                  decoration: const InputDecoration(labelText: 'Email *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: phone,
                  decoration: const InputDecoration(labelText: 'Phone number'),
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: role,
                  decoration: const InputDecoration(labelText: 'Role *'),
                  items: [
                    for (final r in _roles)
                      DropdownMenuItem(value: r, child: Text(r)),
                  ],
                  onChanged: (v) =>
                      setDialogState(() => role = v ?? 'FIELD_AGENT'),
                ),
                TextFormField(
                  controller: password,
                  obscureText: true,
                  decoration: const InputDecoration(labelText: 'Password *'),
                  validator: _requiredValidator,
                ),
              ],
            ),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () {
            if (!formKey.currentState!.validate()) return;
            Navigator.pop(context, <String, dynamic>{
              'fullName': fullName.text.trim(),
              'email': email.text.trim(),
              if (phone.text.trim().isNotEmpty) 'phoneNumber': phone.text.trim(),
              'role': role,
              'password': password.text,
            });
          },
          child: const Text('Create'),
        ),
      ],
    ),
  );
}

Future<({String role, String? reason})?> _showChangeRoleDialog(
    BuildContext context, String currentRole) {
  final formKey = GlobalKey<FormState>();
  final reason = TextEditingController();
  String role = _roles.contains(currentRole) ? currentRole : 'FIELD_AGENT';
  return showDialog<({String role, String? reason})>(
    context: context,
    builder: (context) => AlertDialog(
      title: const Text('Change role'),
      content: SingleChildScrollView(
        child: Form(
          key: formKey,
          child: StatefulBuilder(
            builder: (context, setDialogState) => Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: role,
                  decoration: const InputDecoration(labelText: 'Role *'),
                  items: [
                    for (final r in _roles)
                      DropdownMenuItem(value: r, child: Text(r)),
                  ],
                  onChanged: (v) =>
                      setDialogState(() => role = v ?? 'FIELD_AGENT'),
                ),
                TextFormField(
                  controller: reason,
                  decoration: const InputDecoration(labelText: 'Reason'),
                ),
              ],
            ),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () {
            final r = reason.text.trim();
            Navigator.pop(context, (role: role, reason: r.isEmpty ? null : r));
          },
          child: const Text('Save'),
        ),
      ],
    ),
  );
}

// -----------------------------------------------------------------------------
// Plans
// -----------------------------------------------------------------------------

class _PlansTab extends StatefulWidget {
  const _PlansTab();

  @override
  State<_PlansTab> createState() => _PlansTabState();
}

class _PlansTabState extends State<_PlansTab> {
  bool _loading = true;
  Object? _error;
  List<Map<String, dynamic>> _plans = const [];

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
      final plans = await Session.instance.api.plans();
      if (!mounted) return;
      setState(() {
        _plans = plans;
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

  Future<void> _create() async {
    final values = await _showCreatePlanDialog(context);
    if (values == null) return;
    try {
      await Session.instance.api.createPlan(values);
      if (!mounted) return;
      showMessage(context, 'Plan created.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _toggle(Map<String, dynamic> plan) async {
    try {
      await Session.instance.api
          .setPlanActive(J.str(plan['id']), !J.boolean(plan['active']));
      if (!mounted) return;
      showMessage(context, 'Plan updated.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AsyncView(
      loading: _loading,
      error: _error,
      onRetry: _load,
      isEmpty: _plans.isEmpty,
      emptyMessage: 'No plans.',
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.all(16),
            child: Align(
              alignment: Alignment.centerLeft,
              child: FilledButton.icon(
                onPressed: _create,
                icon: const Icon(Icons.add),
                label: const Text('Create plan'),
              ),
            ),
          ),
          Expanded(
            child: ListView.builder(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: _plans.length,
              itemBuilder: (context, i) {
                final plan = _plans[i];
                final active = J.boolean(plan['active']);
                return Card(
                  child: ListTile(
                    title: Text(J.str(plan['name'], '—')),
                    subtitle: Text(
                      'Deposit ${Fmt.percent(plan['depositPercent'])} · '
                      'Markup ${Fmt.percent(plan['markupPercent'])} · '
                      '${Fmt.int(plan['termInstallments'])} × '
                      '${J.str(plan['frequency'], '')} · '
                      '${J.str(plan['currency'], '')}',
                    ),
                    trailing: IconButton(
                      tooltip: active ? 'Deactivate' : 'Activate',
                      onPressed: () => _toggle(plan),
                      icon: Icon(
                          active ? Icons.toggle_on : Icons.toggle_off_outlined),
                    ),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

Future<Map<String, dynamic>?> _showCreatePlanDialog(BuildContext context) {
  final formKey = GlobalKey<FormState>();
  final name = TextEditingController();
  final deposit = TextEditingController(text: '20');
  final markup = TextEditingController(text: '10');
  final term = TextEditingController(text: '12');
  final currency = TextEditingController(text: 'USD');
  String frequency = 'MONTHLY';
  return showDialog<Map<String, dynamic>>(
    context: context,
    builder: (context) => AlertDialog(
      title: const Text('Create plan'),
      content: SingleChildScrollView(
        child: Form(
          key: formKey,
          child: StatefulBuilder(
            builder: (context, setDialogState) => Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextFormField(
                  controller: name,
                  decoration: const InputDecoration(labelText: 'Name *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: deposit,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration:
                      const InputDecoration(labelText: 'Deposit percent *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: markup,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration:
                      const InputDecoration(labelText: 'Markup percent *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: term,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(
                      labelText: 'Term installments *'),
                  validator: _requiredValidator,
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: frequency,
                  decoration: const InputDecoration(labelText: 'Frequency *'),
                  items: [
                    for (final f in _frequencies)
                      DropdownMenuItem(value: f, child: Text(f)),
                  ],
                  onChanged: (v) =>
                      setDialogState(() => frequency = v ?? 'MONTHLY'),
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: currency.text,
                  decoration: const InputDecoration(labelText: 'Currency *'),
                  items: [
                    for (final c in _currencies)
                      DropdownMenuItem(value: c, child: Text(c)),
                  ],
                  onChanged: (v) => setDialogState(() => currency.text = v ?? 'USD'),
                ),
              ],
            ),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () {
            if (!formKey.currentState!.validate()) return;
            Navigator.pop(context, <String, dynamic>{
              'name': name.text.trim(),
              'depositPercent':
                  J.numOrNull(deposit.text) ?? deposit.text.trim(),
              'markupPercent': J.numOrNull(markup.text) ?? markup.text.trim(),
              'termInstallments': int.tryParse(term.text.trim()) ?? 0,
              'frequency': frequency,
              'currency': currency.text.trim(),
            });
          },
          child: const Text('Create'),
        ),
      ],
    ),
  );
}

// -----------------------------------------------------------------------------
// Exchange rates
// -----------------------------------------------------------------------------

class _RatesTab extends StatefulWidget {
  const _RatesTab();

  @override
  State<_RatesTab> createState() => _RatesTabState();
}

class _RatesTabState extends State<_RatesTab> {
  bool _loading = true;
  Object? _error;
  List<Map<String, dynamic>> _rates = const [];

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
      final rates = await Session.instance.api.exchangeRates();
      if (!mounted) return;
      setState(() {
        _rates = rates;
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

  Future<void> _create() async {
    final values = await _showCreateRateDialog(context);
    if (values == null) return;
    try {
      await Session.instance.api.createExchangeRate(values);
      if (!mounted) return;
      showMessage(context, 'Exchange rate created.');
      _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AsyncView(
      loading: _loading,
      error: _error,
      onRetry: _load,
      isEmpty: _rates.isEmpty,
      emptyMessage: 'No exchange rates.',
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Align(
            alignment: Alignment.centerLeft,
            child: FilledButton.icon(
              onPressed: _create,
              icon: const Icon(Icons.add),
              label: const Text('Add rate'),
            ),
          ),
          const SizedBox(height: 16),
          InfoTable(
            headers: const ['Date', 'Source', 'Base', 'Quote', 'Rate'],
            rows: [
              for (final r in _rates)
                [
                  Fmt.date(r['rateDate']),
                  J.str(r['source'], '—'),
                  J.str(r['baseCurrency'], '—'),
                  J.str(r['quoteCurrency'], '—'),
                  J.str(r['rate'], '—'),
                ],
            ],
          ),
        ],
      ),
    );
  }
}

Future<Map<String, dynamic>?> _showCreateRateDialog(BuildContext context) {
  final formKey = GlobalKey<FormState>();
  final source = TextEditingController(text: 'manual');
  final base = TextEditingController(text: 'USD');
  final quote = TextEditingController(text: 'ZIG');
  final rate = TextEditingController();
  DateTime rateDate = DateTime.now();
  return showDialog<Map<String, dynamic>>(
    context: context,
    builder: (context) => AlertDialog(
      title: const Text('Add exchange rate'),
      content: SingleChildScrollView(
        child: Form(
          key: formKey,
          child: StatefulBuilder(
            builder: (context, setDialogState) => Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                InkWell(
                  onTap: () async {
                    final picked = await showDatePicker(
                      context: context,
                      initialDate: rateDate,
                      firstDate: DateTime(2020),
                      lastDate: DateTime(2100),
                    );
                    if (picked != null) {
                      setDialogState(() => rateDate = picked);
                    }
                  },
                  child: InputDecorator(
                    decoration: const InputDecoration(
                      labelText: 'Rate date *',
                      prefixIcon: Icon(Icons.event),
                    ),
                    child: Text(Fmt.isoDate(rateDate)),
                  ),
                ),
                TextFormField(
                  controller: source,
                  decoration: const InputDecoration(labelText: 'Source *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: base,
                  decoration:
                      const InputDecoration(labelText: 'Base currency *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: quote,
                  decoration:
                      const InputDecoration(labelText: 'Quote currency *'),
                  validator: _requiredValidator,
                ),
                TextFormField(
                  controller: rate,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration: const InputDecoration(labelText: 'Rate *'),
                  validator: _requiredValidator,
                ),
              ],
            ),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () {
            if (!formKey.currentState!.validate()) return;
            Navigator.pop(context, <String, dynamic>{
              'rateDate': Fmt.isoDate(rateDate),
              'source': source.text.trim(),
              'baseCurrency': base.text.trim(),
              'quoteCurrency': quote.text.trim(),
              'rate': J.numOrNull(rate.text) ?? rate.text.trim(),
            });
          },
          child: const Text('Create'),
        ),
      ],
    ),
  );
}

// -----------------------------------------------------------------------------
// Outbox & Operations
// -----------------------------------------------------------------------------

class _OutboxOpsTab extends StatefulWidget {
  const _OutboxOpsTab();

  @override
  State<_OutboxOpsTab> createState() => _OutboxOpsTabState();
}

class _OutboxOpsTabState extends State<_OutboxOpsTab> {
  bool _loading = true;
  bool _acting = false;
  Object? _error;
  String? _statusFilter = 'DEAD_LETTER';
  Map<String, dynamic> _counts = const {};
  List<Map<String, dynamic>> _rows = const [];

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
      final counts = await api.outboxCounts();
      final page = await api.outbox(status: _statusFilter, size: 50);
      if (!mounted) return;
      setState(() {
        _counts = counts;
        _rows = J.list(page['content']);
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

  Future<void> _runOp(Future<void> Function() fn) async {
    setState(() => _acting = true);
    try {
      await fn();
      if (!mounted) return;
      await _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    } finally {
      if (mounted) setState(() => _acting = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AsyncView(
      loading: _loading,
      error: _error,
      onRetry: _load,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          SectionCard(
            title: 'Background schedulers & reconciliation',
            child: Wrap(
              spacing: 12,
              runSpacing: 12,
              children: [
                FilledButton.tonalIcon(
                  onPressed: _acting
                      ? null
                      : () => _runOp(() async {
                            final r =
                                await Session.instance.api.reconcileLedger();
                            if (!context.mounted) return;
                            showMessage(
                              context,
                              'Checked ${J.intg(r['checkedContracts'])} contract(s), '
                              'mismatches: ${J.intg(r['mismatchCount'])}',
                              error: J.intg(r['mismatchCount']) > 0,
                            );
                          }),
                  icon: const Icon(Icons.balance),
                  label: const Text('Run ledger reconciliation'),
                ),
                FilledButton.tonalIcon(
                  onPressed: _acting
                      ? null
                      : () => _runOp(() async {
                            final r = await Session.instance.api
                                .pollPendingPayments();
                            if (!context.mounted) return;
                            showMessage(
                              context,
                              'Confirmed ${J.intg(r['confirmed'])} pending payment(s).',
                            );
                          }),
                  icon: const Icon(Icons.sync),
                  label: const Text('Poll pending payments'),
                ),
                OutlinedButton.icon(
                  onPressed: _acting
                      ? null
                      : () => _runOp(() async {
                            final r = await Session.instance.api
                                .retryAllDeadLetters();
                            if (!context.mounted) return;
                            showMessage(
                              context,
                              'Requeued ${J.intg(r['requeued'])} dead-letter event(s).',
                            );
                          }),
                  icon: const Icon(Icons.replay),
                  label: const Text('Retry all dead-letter events'),
                ),
              ],
            ),
          ),
          SectionCard(
            title: 'Outbox counts · '
                'Pending ${Fmt.int(_counts['pending'])} · '
                'Published ${Fmt.int(_counts['published'])} · '
                'Dead-letter ${Fmt.int(_counts['deadLetter'])}',
            trailing: DropdownButton<String?>(
              value: _statusFilter,
              items: const [
                DropdownMenuItem(value: null, child: Text('All statuses')),
                DropdownMenuItem(value: 'DEAD_LETTER', child: Text('DEAD_LETTER')),
                DropdownMenuItem(value: 'PENDING', child: Text('PENDING')),
                DropdownMenuItem(value: 'PUBLISHED', child: Text('PUBLISHED')),
              ],
              onChanged: (v) {
                setState(() => _statusFilter = v);
                _load();
              },
            ),
            child: _rows.isEmpty
                ? const Text('No outbox events matching filter.')
                : Column(
                    children: [
                      for (final row in _rows)
                        ListTile(
                          title: Text(
                              '${J.str(row['eventType'], '—')} · ${J.str(row['status'], '')}'),
                          subtitle: Text(
                            'Aggregate ${J.str(row['aggregateType'], '')} '
                            '(${J.str(row['aggregateId'], '')}) · '
                            'Attempts: ${Fmt.int(row['attempts'])} · '
                            'Created: ${Fmt.dateTime(row['createdAt'])}',
                          ),
                          trailing: row['status'] == 'DEAD_LETTER' ||
                                  row['status'] == 'FAILED'
                              ? TextButton(
                                  onPressed: _acting
                                      ? null
                                      : () => _runOp(() async {
                                            await Session.instance.api
                                                .retryOutboxEvent(
                                                    J.str(row['id']));
                                            if (!context.mounted) return;
                                            showMessage(
                                                context, 'Event requeued.');
                                          }),
                                  child: const Text('Retry'),
                                )
                              : null,
                        ),
                    ],
                  ),
          ),
        ],
      ),
    );
  }
}

// -----------------------------------------------------------------------------
// Shared bits
// -----------------------------------------------------------------------------

String? _requiredValidator(String? v) =>
    (v == null || v.trim().isEmpty) ? 'Required' : null;

String _initial(String name) {
  final trimmed = name.trim();
  if (trimmed.isEmpty) return '?';
  return trimmed.substring(0, 1).toUpperCase();
}

class _Pager extends StatelessWidget {
  const _Pager({
    required this.page,
    required this.totalPages,
    this.onPrev,
    this.onNext,
  });

  final int page;
  final int totalPages;
  final VoidCallback? onPrev;
  final VoidCallback? onNext;

  @override
  Widget build(BuildContext context) {
    final label = totalPages == 0 ? 'No pages' : 'Page ${page + 1} of $totalPages';
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        IconButton(
          onPressed: onPrev,
          icon: const Icon(Icons.chevron_left),
          tooltip: 'Previous',
        ),
        Text(label),
        IconButton(
          onPressed: onNext,
          icon: const Icon(Icons.chevron_right),
          tooltip: 'Next',
        ),
      ],
    );
  }
}
