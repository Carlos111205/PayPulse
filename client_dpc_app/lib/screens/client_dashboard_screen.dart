import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../state/client_state.dart';
import '../widgets/payment_action_sheet.dart';

/// High-contrast, icon-driven PAYG smartphone financing dashboard for clients
/// with an `ACTIVE` contract.
class ClientDashboardScreen extends ConsumerWidget {
  const ClientDashboardScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(clientStateProvider);
    final notifier = ref.read(clientStateProvider.notifier);
    final contract = state.contract;

    return Scaffold(
      backgroundColor: const Color(0xFFF1F5F9),
      appBar: AppBar(
        backgroundColor: const Color(0xFF0F172A),
        foregroundColor: Colors.white,
        title: const Row(
          children: [
            Icon(Icons.shield_rounded, color: Color(0xFF38BDF8)),
            SizedBox(width: 8),
            Text(
              'PayPulse Account',
              style: TextStyle(fontWeight: FontWeight.w800),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Refresh contract',
            onPressed: state.busy ? null : () => notifier.refreshContract(),
            icon: const Icon(Icons.refresh_rounded),
          ),
          IconButton(
            tooltip: 'Sign out',
            onPressed: () => notifier.signOut(),
            icon: const Icon(Icons.logout_rounded),
          ),
        ],
      ),
      body: contract == null
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: () => notifier.refreshContract(),
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  _StatusHeader(
                    contract: contract,
                    clockTampered: state.clockTamperDetected,
                  ),
                  const SizedBox(height: 16),
                  _ContractSummaryCard(contract: contract),
                  const SizedBox(height: 16),
                  _PaymentActionCard(
                    contract: contract,
                    flow: state.paymentFlow,
                    onMakePayment: () =>
                        showMakePaymentSheet(context, ref, contract),
                    onCheckStatus: () => notifier.checkActivePaymentStatus(),
                    onDismissBanner: () => notifier.resetPaymentFlow(),
                  ),
                  const SizedBox(height: 16),
                  _UpcomingScheduleCard(contract: contract),
                  const SizedBox(height: 16),
                  _ProtectionFooterCard(
                    deviceModel: contract.deviceModel,
                    onCallEmergency: () =>
                        notifier.openEmergencyDialer('+263774664666'),
                  ),
                ],
              ),
            ),
    );
  }
}

class _StatusHeader extends StatelessWidget {
  const _StatusHeader({
    required this.contract,
    required this.clockTampered,
  });

  final ClientContract contract;
  final bool clockTampered;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                contract.customerName,
                style: const TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w800,
                  color: Color(0xFF0F172A),
                ),
              ),
              Text(
                '${contract.phoneE164} • ${contract.contractReference}',
                style: const TextStyle(
                  fontSize: 13,
                  color: Color(0xFF475569),
                ),
              ),
            ],
          ),
        ),
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
          decoration: BoxDecoration(
            color: clockTampered
                ? const Color(0xFFFEF3C7)
                : const Color(0xFFDCFCE7),
            borderRadius: BorderRadius.circular(20),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                clockTampered ? Icons.schedule_rounded : Icons.check_circle,
                size: 16,
                color: clockTampered
                    ? const Color(0xFF92400E)
                    : const Color(0xFF166534),
              ),
              const SizedBox(width: 6),
              Text(
                clockTampered ? 'SYNCED TIME' : 'ACTIVE',
                style: TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w800,
                  color: clockTampered
                      ? const Color(0xFF92400E)
                      : const Color(0xFF166534),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _ContractSummaryCard extends StatelessWidget {
  const _ContractSummaryCard({required this.contract});

  final ClientContract contract;

  @override
  Widget build(BuildContext context) {
    final moneyFmt = NumberFormat.currency(
      symbol: '${contract.currency} ',
      decimalDigits: 2,
    );
    final dueText = contract.nextDueDate == null
        ? 'No pending due date'
        : DateFormat('EEE, dd MMM yyyy • hh:mm a')
            .format(contract.nextDueDate!.toLocal());
    final weeksLabel = contract.remainingWeeks == 1
        ? '1 Week Remaining'
        : '${contract.remainingWeeks} Weeks Remaining';
    final percentText = '${(contract.progressRatio * 100).round()}%';

    return Container(
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: [Color(0xFF0F172A), Color(0xFF1E3A8A)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
        borderRadius: BorderRadius.circular(22),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(Icons.account_balance_wallet_rounded,
                  color: Color(0xFF7DD3FC), size: 22),
              const SizedBox(width: 8),
              const Text(
                'REMAINING BALANCE',
                style: TextStyle(
                  color: Color(0xFFBAE6FD),
                  fontWeight: FontWeight.w700,
                  letterSpacing: 0.9,
                  fontSize: 12,
                ),
              ),
              const Spacer(),
              Text(
                contract.deviceModel,
                style: const TextStyle(color: Colors.white70, fontSize: 12),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            moneyFmt.format(contract.remainingBalance),
            key: const Key('dashboard_remaining_balance'),
            style: const TextStyle(
              color: Colors.white,
              fontSize: 36,
              fontWeight: FontWeight.w900,
              letterSpacing: -0.5,
            ),
          ),
          const SizedBox(height: 16),
          Row(
            children: [
              Expanded(
                child: _MetricTile(
                  icon: Icons.calendar_month_rounded,
                  label: 'Remaining Duration',
                  value: weeksLabel,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: _MetricTile(
                  icon: Icons.event_available_rounded,
                  label: 'Weekly Installment',
                  value: moneyFmt.format(contract.installmentAmount),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
            decoration: BoxDecoration(
              color: Colors.white.withValues(alpha: 0.1),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Row(
              children: [
                const Icon(Icons.access_time_filled_rounded,
                    color: Color(0xFFFDE68A), size: 18),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Next due: $dueText',
                    style: const TextStyle(
                      color: Colors.white,
                      fontWeight: FontWeight.w600,
                      fontSize: 13,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 18),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(
                'Paid ${moneyFmt.format(contract.amountPaid)} of ${moneyFmt.format(contract.totalPrice)}',
                style: const TextStyle(
                  color: Color(0xFFE2E8F0),
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                ),
              ),
              Text(
                percentText,
                style: const TextStyle(
                  color: Color(0xFF4ADE80),
                  fontSize: 14,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          ClipRRect(
            borderRadius: BorderRadius.circular(8),
            child: LinearProgressIndicator(
              value: contract.progressRatio,
              minHeight: 12,
              backgroundColor: Colors.white24,
              valueColor:
                  const AlwaysStoppedAnimation<Color>(Color(0xFF4ADE80)),
            ),
          ),
        ],
      ),
    );
  }
}

class _MetricTile extends StatelessWidget {
  const _MetricTile({
    required this.icon,
    required this.label,
    required this.value,
  });

  final IconData icon;
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(14),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(icon, color: const Color(0xFF93C5FD), size: 20),
          const SizedBox(height: 6),
          Text(
            label,
            style: const TextStyle(color: Colors.white70, fontSize: 11),
          ),
          const SizedBox(height: 2),
          Text(
            value,
            style: const TextStyle(
              color: Colors.white,
              fontWeight: FontWeight.w800,
              fontSize: 14,
            ),
          ),
        ],
      ),
    );
  }
}

class _PaymentActionCard extends StatelessWidget {
  const _PaymentActionCard({
    required this.contract,
    required this.flow,
    required this.onMakePayment,
    required this.onCheckStatus,
    required this.onDismissBanner,
  });

  final ClientContract contract;
  final PaymentFlowState flow;
  final VoidCallback onMakePayment;
  final VoidCallback onCheckStatus;
  final VoidCallback onDismissBanner;

  @override
  Widget build(BuildContext context) {
    final moneyFmt = NumberFormat.currency(
      symbol: '${contract.currency} ',
      decimalDigits: 2,
    );
    final nextPay = contract.installmentAmount > contract.remainingBalance
        ? contract.remainingBalance
        : contract.installmentAmount;

    return Card(
      elevation: 0,
      color: Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(18),
        side: const BorderSide(color: Color(0xFFE2E8F0)),
      ),
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Row(
              children: [
                Icon(Icons.mobile_friendly_rounded,
                    color: Color(0xFF0B57D0), size: 24),
                SizedBox(width: 8),
                Text(
                  'Make a Payment',
                  style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Text(
              'Pay your weekly installment (${moneyFmt.format(nextPay)}) via EcoCash or Paynow.',
              style: const TextStyle(color: Color(0xFF475569)),
            ),
            if (flow.stage != PaymentFlowStage.idle) ...[
              const SizedBox(height: 14),
              PaymentProgressBanner(
                flow: flow,
                onCheckStatus: onCheckStatus,
                onDismiss: onDismissBanner,
              ),
            ],
            const SizedBox(height: 16),
            SizedBox(
              height: 56,
              child: FilledButton.icon(
                key: const Key('make_payment_cta'),
                onPressed: contract.isCompleted ? null : onMakePayment,
                icon: const Icon(Icons.payments_rounded, size: 22),
                label: const Text(
                  'Make Payment',
                  style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _UpcomingScheduleCard extends StatelessWidget {
  const _UpcomingScheduleCard({required this.contract});

  final ClientContract contract;

  @override
  Widget build(BuildContext context) {
    final moneyFmt = NumberFormat.currency(
      symbol: '${contract.currency} ',
      decimalDigits: 2,
    );
    final items = contract.installments.take(5).toList();
    if (items.isEmpty) return const SizedBox.shrink();

    return Card(
      elevation: 0,
      color: Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(18),
        side: const BorderSide(color: Color(0xFFE2E8F0)),
      ),
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'Installments (${contract.paidInstallments}/${contract.totalInstallments} paid)',
              style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w800),
            ),
            const SizedBox(height: 10),
            for (final inst in items)
              ListTile(
                dense: true,
                contentPadding: EdgeInsets.zero,
                leading: Icon(
                  inst.status == 'PAID'
                      ? Icons.check_circle_rounded
                      : Icons.radio_button_unchecked_rounded,
                  color: inst.status == 'PAID'
                      ? const Color(0xFF16A34A)
                      : const Color(0xFF64748B),
                ),
                title: Text(
                  'Installment #${inst.installmentNumber} • ${moneyFmt.format(inst.amount)}',
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
                subtitle: inst.dueDate == null
                    ? null
                    : Text(DateFormat('dd MMM yyyy').format(inst.dueDate!.toLocal())),
                trailing: Text(
                  inst.status,
                  style: TextStyle(
                    fontWeight: FontWeight.w700,
                    fontSize: 12,
                    color: inst.status == 'PAID'
                        ? const Color(0xFF16A34A)
                        : const Color(0xFF0B57D0),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _ProtectionFooterCard extends StatelessWidget {
  const _ProtectionFooterCard({
    required this.deviceModel,
    required this.onCallEmergency,
  });

  final String deviceModel;
  final VoidCallback onCallEmergency;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: const Color(0xFFE2E8F0),
        borderRadius: BorderRadius.circular(14),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              const Icon(Icons.security_rounded, color: Color(0xFF334155)),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  'PayPulse Device Protection is active on $deviceModel. App uninstallation is locked until your final payment is complete.',
                  style: const TextStyle(
                    fontSize: 12,
                    color: Color(0xFF334155),
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              key: const Key('dashboard_emergency_call_btn'),
              onPressed: onCallEmergency,
              icon: const Icon(Icons.emergency_rounded,
                  size: 18, color: Color(0xFFDC2626)),
              label: const Text(
                'Emergency Call: +263774664666',
                style: TextStyle(
                  color: Color(0xFF991B1B),
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
