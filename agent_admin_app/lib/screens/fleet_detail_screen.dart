import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';
import '../widgets/customer_kyc_card.dart';

class FleetDetailScreen extends StatefulWidget {
  const FleetDetailScreen({
    super.key,
    required this.contractId,
    this.reference,
  });

  final String contractId;
  final String? reference;

  @override
  State<FleetDetailScreen> createState() => _FleetDetailScreenState();
}

class _FleetDetailScreenState extends State<FleetDetailScreen> {
  bool _loading = true;
  Object? _error;
  Map<String, dynamic> _detail = const {};
  bool _acting = false;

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
      final detail = await Session.instance.api.fleetDetail(widget.contractId);
      if (!mounted) return;
      setState(() {
        _detail = detail;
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

  Future<void> _runAction(Future<void> Function() action) async {
    setState(() => _acting = true);
    try {
      await action();
      if (!mounted) return;
      showMessage(context, 'Action applied.');
      await _load();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    } finally {
      if (mounted) setState(() => _acting = false);
    }
  }

  Future<void> _lock() async {
    final values = await _showActionDialog(
      title: 'Lock device',
      reasonRequired: true,
    );
    if (values == null) return;
    await _runAction(() => Session.instance.api
        .deviceLock(widget.contractId, values.reason));
  }

  Future<void> _temporaryUnlock() async {
    final values = await _showActionDialog(
      title: 'Temporary unlock',
      reasonRequired: true,
      untilRequired: true,
    );
    if (values == null) return;
    await _runAction(() => Session.instance.api.deviceTemporaryUnlock(
        widget.contractId, values.reason, values.until!));
  }

  Future<void> _grace() async {
    final values = await _showActionDialog(
      title: 'Grant grace period',
      reasonRequired: true,
      hoursRequired: true,
    );
    if (values == null) return;
    await _runAction(() => Session.instance.api
        .deviceGrace(widget.contractId, values.reason, values.hours!));
  }

  Future<void> _release() async {
    final values = await _showActionDialog(
      title: 'Release device',
      reasonRequired: true,
      secondApprover: true,
    );
    if (values == null) return;
    await _runAction(() => Session.instance.api.deviceRelease(
        widget.contractId, values.reason, values.secondApproverEmail));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('Fleet · ${widget.reference ?? widget.contractId}'),
        actions: [
          IconButton(
            tooltip: 'Refresh',
            onPressed: _acting ? null : _load,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: AsyncView(
        loading: _loading,
        error: _error,
        onRetry: _load,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            _summary(),
            _actions(),
            if (J.strOrNull(J.map(_detail['contract'])['customerId']) != null)
              CustomerKycCard(
                customerId: J.str(J.map(_detail['contract'])['customerId']),
                onUploaded: _load,
              ),
            _schedule(),
            _payments(),
            _commands(),
            _events(),
          ],
        ),
      ),
    );
  }

  Widget _summary() {
    final contract = J.map(_detail['contract']);
    final currency = J.strOrNull(contract['currency']);
    return SectionCard(
      title: 'Contract summary',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          KeyValue(
              label: 'Reference',
              value: J.str(contract['contractReference'], '—')),
          KeyValue(label: 'Status', value: J.str(contract['status'], '—')),
          KeyValue(label: 'Currency', value: currency ?? '—'),
          KeyValue(
              label: 'Total price', value: Fmt.money(contract['totalPrice'], currency)),
          KeyValue(
              label: 'Financed amount',
              value: Fmt.money(contract['financedAmount'], currency)),
          KeyValue(
              label: 'Principal balance',
              value: Fmt.money(contract['principalBalance'], currency)),
          KeyValue(
              label: 'Installment',
              value: Fmt.money(contract['installmentAmount'], currency)),
          KeyValue(
              label: 'Next due', value: Fmt.date(contract['nextDueDate'])),
          KeyValue(
              label: 'Device', value: J.str(contract['deviceModel'], '—')),
          KeyValue(label: 'IMEI', value: J.str(contract['imei1'], '—')),
          KeyValue(
              label: 'Lock status', value: J.str(contract['lockStatus'], '—')),
          KeyValue(
              label: 'Lock reason', value: J.str(contract['lockReason'], '—')),
          KeyValue(
              label: 'Temp unlock until',
              value: Fmt.dateTime(contract['temporaryUnlockUntil'])),
          KeyValue(
              label: 'Battery', value: J.str(contract['batteryLevel'], '—')),
          KeyValue(
              label: 'OS version', value: J.str(contract['osVersion'], '—')),
          KeyValue(
              label: 'Last heartbeat',
              value: Fmt.dateTime(contract['lastHeartbeatAt'])),
          KeyValue(
              label: 'Customer', value: J.str(contract['customerName'], '—')),
          KeyValue(
              label: 'Customer phone',
              value: J.str(contract['customerPhone'], '—')),
          KeyValue(label: 'Agent', value: J.str(contract['agentName'], '—')),
        ],
      ),
    );
  }

  Widget _actions() {
    return SectionCard(
      title: 'Admin actions',
      child: Wrap(
        spacing: 12,
        runSpacing: 12,
        children: [
          FilledButton.tonalIcon(
            onPressed: _acting ? null : _lock,
            icon: const Icon(Icons.lock_outline),
            label: const Text('Lock'),
          ),
          FilledButton.tonalIcon(
            onPressed: _acting ? null : _temporaryUnlock,
            icon: const Icon(Icons.lock_open_outlined),
            label: const Text('Temporary unlock'),
          ),
          FilledButton.tonalIcon(
            onPressed: _acting ? null : _grace,
            icon: const Icon(Icons.hourglass_bottom),
            label: const Text('Grace'),
          ),
          FilledButton.tonalIcon(
            onPressed: _acting ? null : _release,
            icon: const Icon(Icons.lock_reset),
            label: const Text('Release'),
          ),
        ],
      ),
    );
  }

  Widget _simpleTable(String title, List<String> headers, List<List<String>> rows) {
    return SectionCard(
      title: title,
      child: InfoTable(headers: headers, rows: rows),
    );
  }

  Widget _schedule() {
    final schedule = J.list(_detail['schedule']);
    return _simpleTable('Installment schedule', const [
      '#',
      'Due date',
      'Amount',
      'Paid',
      'Status',
    ], [
      for (final s in schedule)
        [
          J.str(s['number'], '—'),
          Fmt.date(s['dueDate']),
          Fmt.money(s['amount']),
          Fmt.money(s['amountPaid']),
          J.str(s['status'], '—'),
        ],
    ]);
  }

  Widget _payments() {
    final payments = J.list(_detail['payments']);
    return _simpleTable('Payments', const [
      'Amount',
      'Currency',
      'Gateway',
      'Reference',
      'Status',
      'Receipt',
      'Created',
    ], [
      for (final p in payments)
        [
          Fmt.money(p['amount']),
          J.str(p['currency'], '—'),
          J.str(p['gateway'], '—'),
          J.str(p['gatewayReference'], '—'),
          J.str(p['status'], '—'),
          J.str(p['receiptNumber'], '—'),
          Fmt.dateTime(p['createdAt']),
        ],
    ]);
  }

  Widget _commands() {
    final commands = J.list(_detail['commands']);
    return _simpleTable('Commands', const [
      'Type',
      'Status',
      'Attempts',
      'Issued',
      'Acked',
    ], [
      for (final c in commands)
        [
          J.str(c['type'], '—'),
          J.str(c['status'], '—'),
          Fmt.int(c['attempts']),
          Fmt.dateTime(c['issuedAt']),
          Fmt.dateTime(c['ackedAt']),
        ],
    ]);
  }

  Widget _events() {
    final events = J.list(_detail['events']);
    return _simpleTable('Events', const [
      'Type',
      'Payload',
      'Created',
    ], [
      for (final e in events)
        [
          J.str(e['type'], '—'),
          J.str(e['payload'], '—'),
          Fmt.dateTime(e['createdAt']),
        ],
    ]);
  }

  Future<_ActionValues?> _showActionDialog({
    required String title,
    bool reasonRequired = false,
    bool untilRequired = false,
    bool hoursRequired = false,
    bool secondApprover = false,
  }) async {
    final reasonController = TextEditingController();
    final hoursController = TextEditingController(text: '24');
    final approverController = TextEditingController();
    DateTime? until;
    final formKey = GlobalKey<FormState>();

    final result = await showDialog<_ActionValues>(
      context: context,
      builder: (context) {
        return StatefulBuilder(
          builder: (context, setDialogState) {
            return AlertDialog(
              title: Text(title),
              content: SingleChildScrollView(
                child: Form(
                  key: formKey,
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      TextFormField(
                        controller: reasonController,
                        maxLines: 2,
                        decoration: InputDecoration(
                          labelText:
                              reasonRequired ? 'Reason *' : 'Reason',
                        ),
                        validator: reasonRequired
                            ? (v) => (v == null || v.trim().isEmpty)
                                ? 'Reason is required'
                                : null
                            : null,
                      ),
                      if (hoursRequired) ...[
                        const SizedBox(height: 12),
                        TextFormField(
                          controller: hoursController,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(
                            labelText: 'Hours *',
                          ),
                          validator: (v) {
                            final n = int.tryParse((v ?? '').trim());
                            if (n == null || n <= 0) {
                              return 'Enter a positive number of hours';
                            }
                            return null;
                          },
                        ),
                      ],
                      if (secondApprover) ...[
                        const SizedBox(height: 12),
                        TextFormField(
                          controller: approverController,
                          decoration: const InputDecoration(
                            labelText: 'Second approver email',
                          ),
                        ),
                      ],
                      if (untilRequired) ...[
                        const SizedBox(height: 12),
                        InkWell(
                          onTap: () async {
                            final now = DateTime.now();
                            final date = await showDatePicker(
                              context: context,
                              initialDate: until ?? now.add(const Duration(days: 1)),
                              firstDate: now,
                              lastDate: now.add(const Duration(days: 365)),
                            );
                            if (date == null) return;
                            if (!context.mounted) return;
                            final time = await showTimePicker(
                              context: context,
                              initialTime: TimeOfDay.fromDateTime(
                                  until ?? now),
                            );
                            setDialogState(() {
                              until = DateTime(
                                date.year,
                                date.month,
                                date.day,
                                time?.hour ?? 0,
                                time?.minute ?? 0,
                              );
                            });
                          },
                          child: InputDecorator(
                            decoration: const InputDecoration(
                              labelText: 'Until (ISO-8601) *',
                              prefixIcon: Icon(Icons.schedule),
                            ),
                            child: Text(until == null
                                ? 'Select date & time'
                                : Fmt.isoDateTime(until!)),
                          ),
                        ),
                      ],
                    ],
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
                    if (untilRequired && until == null) {
                      showMessage(context, 'Please choose an until date.',
                          error: true);
                      return;
                    }
                    Navigator.pop(
                      context,
                      _ActionValues(
                        reason: reasonController.text.trim(),
                        until: until == null ? null : Fmt.isoDateTime(until!),
                        hours: int.tryParse(hoursController.text.trim()),
                        secondApproverEmail:
                            approverController.text.trim().isEmpty
                                ? null
                                : approverController.text.trim(),
                      ),
                    );
                  },
                  child: const Text('Apply'),
                ),
              ],
            );
          },
        );
      },
    );
    return result;
  }
}

class _ActionValues {
  _ActionValues({
    required this.reason,
    this.until,
    this.hours,
    this.secondApproverEmail,
  });

  final String reason;
  final String? until;
  final int? hours;
  final String? secondApproverEmail;
}
