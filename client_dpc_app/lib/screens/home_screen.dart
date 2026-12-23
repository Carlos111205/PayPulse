import 'dart:async';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../state/device_controller.dart';

/// Customer home: lock status, amount due, next due date, countdown to lock,
/// support phone and a manual "Sync now" button.
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, required this.controller, this.onOpenPay});

  final DeviceController controller;
  final VoidCallback? onOpenPay;

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  @override
  Widget build(BuildContext context) {
    final c = widget.controller;
    final lease = c.lease;
    final theme = Theme.of(context);
    final dateFormat = DateFormat.yMMMd().add_jm();

    return RefreshIndicator(
      onRefresh: () => c.syncNow(),
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: <Widget>[
          _StatusHeader(controller: c),
          const SizedBox(height: 12),
          if (!c.adminActive) _AdminWarning(controller: c),
          _InfoCard(
            children: <Widget>[
              _InfoRow(
                icon: Icons.attach_money,
                label: 'Amount due',
                value: lease?.amountDue?.toString() ?? '—',
              ),
              _InfoRow(
                icon: Icons.event,
                label: 'Next due date',
                value: lease?.nextDueDateDate == null
                    ? (lease?.nextDueDate ?? '—')
                    : dateFormat.format(lease!.nextDueDateDate!.toLocal()),
              ),
              _InfoRow(
                icon: Icons.timer_outlined,
                label: 'Countdown to lock',
                valueWidget: _CountdownWidget(controller: c),
              ),
              _InfoRow(
                icon: Icons.support_agent,
                label: 'Support phone',
                value: lease?.supportPhone ?? '—',
              ),
              _InfoRow(
                icon: Icons.receipt_long,
                label: 'Contract',
                value: c.contractReference ?? lease?.contractReference ?? '—',
              ),
            ],
          ),
          const SizedBox(height: 16),
          if (c.isLocked) ...<Widget>[
            Row(
              children: <Widget>[
                Expanded(
                  child: FilledButton.icon(
                    onPressed: widget.onOpenPay,
                    icon: const Icon(Icons.payment),
                    label: const Text('Pay to unlock'),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: OutlinedButton.icon(
                    onPressed: c.openEmergencyDialer,
                    icon: const Icon(Icons.emergency),
                    label: const Text('Emergency +263774664666'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
          ],
          Row(
            children: <Widget>[
              Expanded(
                child: FilledButton.icon(
                  onPressed: c.busy ? null : () => _sync(context),
                  icon: c.busy
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.sync),
                  label: Text(c.busy ? 'Syncing…' : 'Sync now'),
                ),
              ),
              const SizedBox(width: 12),
              OutlinedButton.icon(
                onPressed: c.callSupport,
                icon: const Icon(Icons.call),
                label: const Text('Support'),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              onPressed: () => _showConsentDialog(context, c),
              icon: const Icon(Icons.privacy_tip_outlined, size: 18),
              label: const Text('Financing consent & device protection terms'),
            ),
          ),
          if (c.notice != null) ...<Widget>[
            const SizedBox(height: 8),
            Text(c.notice!, style: theme.textTheme.bodySmall),
          ],
          if (c.lastError != null) ...<Widget>[
            const SizedBox(height: 8),
            Text(c.lastError!, style: TextStyle(color: theme.colorScheme.error)),
          ],
          const SizedBox(height: 8),
          if (c.lastSyncAt != null)
            Text(
              'Last sync: ${dateFormat.format(c.lastSyncAt!.toLocal())}',
              style: theme.textTheme.bodySmall,
            ),
        ],
      ),
    );
  }

  Future<void> _sync(BuildContext context) async {
    final messenger = ScaffoldMessenger.of(context);
    final ok = await widget.controller.syncNow();
    if (!mounted) return;
    messenger.showSnackBar(
      SnackBar(content: Text(ok ? 'Synced with server' : 'Sync failed: ${widget.controller.lastError}')),
    );
  }

  Future<void> _showConsentDialog(BuildContext context, DeviceController c) {
    final ref = c.contractReference ?? c.lease?.contractReference ?? 'Pending';
    return showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Financing & Device Control Consent'),
        content: SingleChildScrollView(
          child: Text(
            'Contract: $ref\n\n'
            '• This device is financed on a Pay-As-You-Go (PAYG) plan.\n'
            '• While financed, PayPulse enforces payment deadlines using signed policy leases and tamper-resistant trusted time.\n'
            '• If an installment becomes overdue past its grace window, the device may lock automatically even when offline.\n'
            '• Emergency calls (+263774664666), PayPulse support calls, and payment screens ALWAYS remain accessible when locked.\n'
            '• Once the contract is fully settled, PayPulse permanently releases Device Owner restrictions.',
          ),
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Close'),
          ),
        ],
      ),
    );
  }
}

class _StatusHeader extends StatelessWidget {
  const _StatusHeader({required this.controller});

  final DeviceController controller;

  @override
  Widget build(BuildContext context) {
    final status = controller.lease?.lockStatus ?? 'UNKNOWN';
    final locked = controller.lockedOffline || status == 'LOCKED';
    final color = locked
        ? Theme.of(context).colorScheme.errorContainer
        : Theme.of(context).colorScheme.primaryContainer;
    final icon = locked ? Icons.lock : Icons.lock_open;
    final label = controller.lockedOffline ? 'LOCKED (offline)' : status;
    return Card(
      color: color,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          children: <Widget>[
            Icon(icon, size: 36),
            const SizedBox(width: 16),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text('Device lock status',
                      style: Theme.of(context).textTheme.labelMedium),
                  const SizedBox(height: 4),
                  Text(label, style: Theme.of(context).textTheme.titleLarge),
                  if (controller.lease?.lockReason != null &&
                      controller.lease!.lockReason!.isNotEmpty)
                    Text('Reason: ${controller.lease!.lockReason}',
                        style: Theme.of(context).textTheme.bodySmall),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _AdminWarning extends StatelessWidget {
  const _AdminWarning({required this.controller});

  final DeviceController controller;

  @override
  Widget build(BuildContext context) {
    return Card(
      color: Theme.of(context).colorScheme.errorContainer,
      child: ListTile(
        leading: const Icon(Icons.gpp_maybe),
        title: const Text('Device admin inactive'),
        subtitle: const Text('Protection is disabled. Re-enable device admin.'),
        trailing: TextButton(
          onPressed: controller.requestDeviceAdmin,
          child: const Text('Enable'),
        ),
      ),
    );
  }
}

class _InfoCard extends StatelessWidget {
  const _InfoCard({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Column(children: children),
      ),
    );
  }
}

class _InfoRow extends StatelessWidget {
  const _InfoRow({
    required this.icon,
    required this.label,
    this.value,
    this.valueWidget,
  });

  final IconData icon;
  final String label;
  final String? value;
  final Widget? valueWidget;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: Icon(icon),
      title: Text(label),
      trailing: valueWidget ??
          Text(value ?? '—', style: Theme.of(context).textTheme.titleMedium),
    );
  }
}

/// Live countdown to the lock deadline, rebuilt every second from the trusted
/// clock reading.
class _CountdownWidget extends StatefulWidget {
  const _CountdownWidget({required this.controller});

  final DeviceController controller;

  @override
  State<_CountdownWidget> createState() => _CountdownWidgetState();
}

class _CountdownWidgetState extends State<_CountdownWidget> {
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (widget.controller.lockedOffline) {
      return Text('Locked', style: Theme.of(context).textTheme.titleMedium);
    }
    final deadline = widget.controller.lockDeadline;
    if (deadline == null) {
      return Text('—', style: Theme.of(context).textTheme.titleMedium);
    }
    final remaining = deadline.difference(DateTime.now());
    if (remaining.isNegative) {
      return Text('Due now', style: TextStyle(color: Theme.of(context).colorScheme.error));
    }
    final days = remaining.inDays;
    final hours = remaining.inHours % 24;
    final minutes = remaining.inMinutes % 60;
    final seconds = remaining.inSeconds % 60;
    final text = days > 0
        ? '${days}d ${hours}h ${minutes}m'
        : '${hours}h ${minutes}m ${seconds}s';
    return Text(text, style: Theme.of(context).textTheme.titleMedium);
  }
}
