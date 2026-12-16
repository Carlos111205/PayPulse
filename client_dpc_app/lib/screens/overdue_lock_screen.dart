import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../state/client_state.dart';
import '../widgets/payment_action_sheet.dart';

/// Persistent full-screen Kiosk Lock screen shown whenever the financing
/// contract is `OVERDUE` or the offline encrypted clock detects an expired
/// due timestamp.
class OverdueLockScreen extends ConsumerWidget {
  const OverdueLockScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(clientStateProvider);
    final notifier = ref.read(clientStateProvider.notifier);
    final contract = state.contract;
    final fmt = NumberFormat.currency(
      symbol: '${contract?.currency ?? 'USD'} ',
      decimalDigits: 2,
    );

    final payAmount = contract == null
        ? 0.0
        : (contract.installmentAmount > contract.remainingBalance
            ? contract.remainingBalance
            : contract.installmentAmount);

    return PopScope(
      canPop: false,
      child: Scaffold(
        backgroundColor: const Color(0xFF0F172A),
        body: SafeArea(
          child: Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(24),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 460),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Container(
                      padding: const EdgeInsets.all(22),
                      decoration: BoxDecoration(
                        color: const Color(0xFF7F1D1D).withValues(alpha: 0.45),
                        borderRadius: BorderRadius.circular(22),
                        border: Border.all(
                          color: const Color(0xFFEF4444).withValues(alpha: 0.7),
                        ),
                      ),
                      child: Column(
                        children: [
                          const Icon(
                            Icons.lock_clock_rounded,
                            size: 64,
                            color: Color(0xFFFCA5A5),
                          ),
                          const SizedBox(height: 14),
                          const Text(
                            'DEVICE LOCKED',
                            style: TextStyle(
                              color: Color(0xFFFCA5A5),
                              fontWeight: FontWeight.w900,
                              letterSpacing: 1.5,
                              fontSize: 13,
                            ),
                          ),
                          const SizedBox(height: 8),
                          const Text(
                            'Payment Overdue. Please complete your weekly installment to unlock and continue using your phone.',
                            textAlign: TextAlign.center,
                            style: TextStyle(
                              color: Colors.white,
                              fontSize: 20,
                              fontWeight: FontWeight.w800,
                              height: 1.3,
                            ),
                          ),
                          if (state.clockTamperDetected) ...[
                            const SizedBox(height: 12),
                            Container(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 12,
                                vertical: 6,
                              ),
                              decoration: BoxDecoration(
                                color: const Color(0xFF92400E),
                                borderRadius: BorderRadius.circular(20),
                              ),
                              child: const Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Icon(Icons.warning_amber_rounded,
                                      size: 16, color: Colors.white),
                                  SizedBox(width: 6),
                                  Text(
                                    'System clock tampering blocked',
                                    style: TextStyle(
                                      color: Colors.white,
                                      fontSize: 12,
                                      fontWeight: FontWeight.w700,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                    const SizedBox(height: 18),
                    if (contract != null)
                      Container(
                        padding: const EdgeInsets.all(18),
                        decoration: BoxDecoration(
                          color: const Color(0xFF1E293B),
                          borderRadius: BorderRadius.circular(18),
                        ),
                        child: Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  const Text(
                                    'Installment Due',
                                    style: TextStyle(
                                        color: Colors.white70, fontSize: 13),
                                  ),
                                  const SizedBox(height: 4),
                                  FittedBox(
                                    fit: BoxFit.scaleDown,
                                    alignment: Alignment.centerLeft,
                                    child: Text(
                                      fmt.format(payAmount),
                                      style: const TextStyle(
                                        color: Colors.white,
                                        fontSize: 26,
                                        fontWeight: FontWeight.w900,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.end,
                                children: [
                                  const Text(
                                    'Remaining Balance',
                                    style: TextStyle(
                                        color: Colors.white70, fontSize: 13),
                                  ),
                                  const SizedBox(height: 4),
                                  FittedBox(
                                    fit: BoxFit.scaleDown,
                                    alignment: Alignment.centerRight,
                                    child: Text(
                                      fmt.format(contract.remainingBalance),
                                      style: const TextStyle(
                                        color: Color(0xFF93C5FD),
                                        fontSize: 18,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                    if (state.paymentFlow.stage != PaymentFlowStage.idle) ...[
                      const SizedBox(height: 16),
                      PaymentProgressBanner(
                        flow: state.paymentFlow,
                        onCheckStatus: () => notifier.checkActivePaymentStatus(),
                      ),
                    ],
                    const SizedBox(height: 20),
                    SizedBox(
                      height: 58,
                      child: FilledButton.icon(
                        key: const Key('pay_now_unlock_button'),
                        style: FilledButton.styleFrom(
                          backgroundColor: const Color(0xFF22C55E),
                          foregroundColor: const Color(0xFF052E16),
                        ),
                        onPressed: contract == null
                            ? null
                            : () => showMakePaymentSheet(
                                  context,
                                  ref,
                                  contract,
                                  defaultTitle: 'Pay Now to Unlock',
                                ),
                        icon: const Icon(Icons.lock_open_rounded, size: 24),
                        label: const Text(
                          'Pay Now to Unlock',
                          style: TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(
                        foregroundColor: Colors.white,
                        side: const BorderSide(color: Colors.white24),
                        minimumSize: const Size.fromHeight(48),
                      ),
                      onPressed:
                          state.busy ? null : () => notifier.refreshContract(),
                      icon: const Icon(Icons.sync_rounded),
                      label: const Text('Already Paid? Refresh & Unlock'),
                    ),
                    const SizedBox(height: 20),
                    Row(
                      children: [
                        Expanded(
                          child: OutlinedButton.icon(
                            key: const Key('emergency_999_button'),
                            style: OutlinedButton.styleFrom(
                              foregroundColor: const Color(0xFFFCA5A5),
                              side: const BorderSide(color: Color(0xFFEF4444)),
                              minimumSize: const Size.fromHeight(48),
                            ),
                            onPressed: () => notifier.openEmergencyDialer('999'),
                            icon: const Icon(Icons.emergency_rounded),
                            label: const Text('Emergency 999'),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: OutlinedButton.icon(
                            key: const Key('emergency_112_button'),
                            style: OutlinedButton.styleFrom(
                              foregroundColor: const Color(0xFFFCA5A5),
                              side: const BorderSide(color: Color(0xFFEF4444)),
                              minimumSize: const Size.fromHeight(48),
                            ),
                            onPressed: () => notifier.openEmergencyDialer('112'),
                            icon: const Icon(Icons.local_phone_rounded),
                            label: const Text('Emergency 112'),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
