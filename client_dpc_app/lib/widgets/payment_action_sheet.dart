import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../state/client_state.dart';

/// Shared real-time payment sheet & status banner reused by both
/// [ClientDashboardScreen] and [OverdueLockScreen].
class PaymentProgressBanner extends StatelessWidget {
  const PaymentProgressBanner({
    super.key,
    required this.flow,
    required this.onCheckStatus,
    this.onDismiss,
  });

  final PaymentFlowState flow;
  final VoidCallback onCheckStatus;
  final VoidCallback? onDismiss;

  @override
  Widget build(BuildContext context) {
    if (flow.stage == PaymentFlowStage.idle) {
      return const SizedBox.shrink();
    }
    final isError = flow.stage == PaymentFlowStage.failed;
    final isDone = flow.stage == PaymentFlowStage.balanceUpdated ||
        flow.stage == PaymentFlowStage.paymentConfirmed;

    final Color bgColor = isError
        ? const Color(0xFFFEE2E2)
        : isDone
            ? const Color(0xFFDCFCE7)
            : const Color(0xFFDBEAFE);
    final Color fgColor = isError
        ? const Color(0xFF991B1B)
        : isDone
            ? const Color(0xFF166534)
            : const Color(0xFF1E40AF);

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: bgColor,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: fgColor.withValues(alpha: 0.3)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(
                isError
                    ? Icons.error_outline_rounded
                    : isDone
                        ? Icons.check_circle_rounded
                        : Icons.phonelink_ring_rounded,
                color: fgColor,
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  flow.stageLabel,
                  style: TextStyle(
                    color: fgColor,
                    fontWeight: FontWeight.w800,
                    fontSize: 15,
                  ),
                ),
              ),
              if (onDismiss != null && !flow.isBusy)
                IconButton(
                  onPressed: onDismiss,
                  icon: Icon(Icons.close, color: fgColor, size: 18),
                  visualDensity: VisualDensity.compact,
                ),
            ],
          ),
          const SizedBox(height: 8),
          _StepPills(stage: flow.stage, accent: fgColor),
          if (flow.instructions != null && flow.instructions!.isNotEmpty) ...[
            const SizedBox(height: 8),
            Text(
              flow.instructions!,
              style: TextStyle(color: fgColor, fontSize: 13),
            ),
          ],
          if (flow.stage == PaymentFlowStage.pendingPinPrompt) ...[
            const SizedBox(height: 10),
            OutlinedButton.icon(
              onPressed: onCheckStatus,
              icon: const Icon(Icons.refresh_rounded, size: 18),
              label: const Text("I've Entered My PIN — Check Status"),
              style: OutlinedButton.styleFrom(foregroundColor: fgColor),
            ),
          ],
        ],
      ),
    );
  }
}

class _StepPills extends StatelessWidget {
  const _StepPills({required this.stage, required this.accent});

  final PaymentFlowStage stage;
  final Color accent;

  @override
  Widget build(BuildContext context) {
    final s1 = stage == PaymentFlowStage.pendingPinPrompt ||
        stage == PaymentFlowStage.paymentConfirmed ||
        stage == PaymentFlowStage.balanceUpdated;
    final s2 = stage == PaymentFlowStage.paymentConfirmed ||
        stage == PaymentFlowStage.balanceUpdated;
    final s3 = stage == PaymentFlowStage.balanceUpdated;

    return Wrap(
      spacing: 6,
      runSpacing: 6,
      children: [
        _pill('1. Pending PIN Prompt', s1),
        _pill('2. Payment Confirmed', s2),
        _pill('3. Balance Updated', s3),
      ],
    );
  }

  Widget _pill(String label, bool active) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      decoration: BoxDecoration(
        color: active ? accent : Colors.white.withValues(alpha: 0.7),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Text(
        label,
        style: TextStyle(
          fontSize: 11,
          fontWeight: FontWeight.w700,
          color: active ? Colors.white : accent,
        ),
      ),
    );
  }
}

Future<void> showMakePaymentSheet(
  BuildContext context,
  WidgetRef ref,
  ClientContract contract, {
  String defaultTitle = 'Make Weekly Payment',
}) async {
  await showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
    ),
    builder: (ctx) => _MakePaymentSheet(
      contract: contract,
      title: defaultTitle,
    ),
  );
}

class _MakePaymentSheet extends ConsumerStatefulWidget {
  const _MakePaymentSheet({
    required this.contract,
    required this.title,
  });

  final ClientContract contract;
  final String title;

  @override
  ConsumerState<_MakePaymentSheet> createState() => _MakePaymentSheetState();
}

class _MakePaymentSheetState extends ConsumerState<_MakePaymentSheet> {
  late final TextEditingController _phoneController;
  String _gateway = 'ECOCASH';
  bool _payFullBalance = false;

  @override
  void initState() {
    super.initState();
    _phoneController = TextEditingController(text: widget.contract.phoneE164);
  }

  @override
  void dispose() {
    _phoneController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(clientStateProvider);
    final fmt = NumberFormat.currency(
      symbol: '${widget.contract.currency} ',
      decimalDigits: 2,
    );
    final weeklyAmount = widget.contract.installmentAmount >
            widget.contract.remainingBalance
        ? widget.contract.remainingBalance
        : widget.contract.installmentAmount;
    final selectedAmount =
        _payFullBalance ? widget.contract.remainingBalance : weeklyAmount;

    return Padding(
      padding: EdgeInsets.only(
        left: 20,
        right: 20,
        top: 20,
        bottom: MediaQuery.viewInsetsOf(context).bottom + 20,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              const Icon(Icons.payments_rounded, size: 28, color: Color(0xFF0B57D0)),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  widget.title,
                  style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w800),
                ),
              ),
              IconButton(
                onPressed: () => Navigator.of(context).pop(),
                icon: const Icon(Icons.close),
              ),
            ],
          ),
          const SizedBox(height: 12),
          SegmentedButton<bool>(
            segments: [
              ButtonSegment<bool>(
                value: false,
                label: Text('Installment (${fmt.format(weeklyAmount)})'),
              ),
              ButtonSegment<bool>(
                value: true,
                label: Text(
                    'Pay Full (${fmt.format(widget.contract.remainingBalance)})'),
              ),
            ],
            selected: <bool>{_payFullBalance},
            onSelectionChanged: (s) =>
                setState(() => _payFullBalance = s.first),
          ),
          const SizedBox(height: 12),
          DropdownButtonFormField<String>(
            initialValue: _gateway,
            decoration: const InputDecoration(
              labelText: 'Mobile Money Method',
              border: OutlineInputBorder(),
              prefixIcon: Icon(Icons.account_balance_wallet_outlined),
            ),
            items: const [
              DropdownMenuItem(value: 'ECOCASH', child: Text('EcoCash (Paynow Push)')),
              DropdownMenuItem(value: 'PAYNOW', child: Text('Paynow Express')),
              DropdownMenuItem(value: 'PESEPAY', child: Text('Pesepay Online')),
            ],
            onChanged: (v) {
              if (v != null) setState(() => _gateway = v);
            },
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _phoneController,
            keyboardType: TextInputType.phone,
            decoration: const InputDecoration(
              labelText: 'EcoCash / Mobile Number',
              hintText: '+263 77...',
              border: OutlineInputBorder(),
              prefixIcon: Icon(Icons.phone_android_rounded),
            ),
          ),
          const SizedBox(height: 14),
          PaymentProgressBanner(
            flow: state.paymentFlow,
            onCheckStatus: () =>
                ref.read(clientStateProvider.notifier).checkActivePaymentStatus(),
          ),
          const SizedBox(height: 14),
          SizedBox(
            height: 52,
            child: FilledButton.icon(
              onPressed: state.paymentFlow.isBusy
                  ? null
                  : () async {
                      await ref
                          .read(clientStateProvider.notifier)
                          .initiateWeeklyPayment(
                            amount: selectedAmount,
                            payerMsisdn: _phoneController.text.trim(),
                            gateway: _gateway,
                          );
                    },
              icon: const Icon(Icons.lock_open_rounded),
              label: Text(
                'Send Payment Prompt (${fmt.format(selectedAmount)})',
                style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
