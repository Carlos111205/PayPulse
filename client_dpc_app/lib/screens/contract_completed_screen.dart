import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../state/client_state.dart';

/// Shown when `remainingBalance <= 0` and `remainingWeeks == 0` (`COMPLETED`).
/// Disables all payment controls and confirms native Device Owner release so
/// the client can freely uninstall the application.
class ContractCompletedScreen extends ConsumerWidget {
  const ContractCompletedScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(clientStateProvider);
    final notifier = ref.read(clientStateProvider.notifier);
    final contract = state.contract;
    final fmt = NumberFormat.currency(
      symbol: '${contract?.currency ?? 'USD'} ',
      decimalDigits: 2,
    );

    return Scaffold(
      backgroundColor: const Color(0xFFF0FDF4),
      appBar: AppBar(
        backgroundColor: const Color(0xFF166534),
        foregroundColor: Colors.white,
        title: const Text(
          'Contract Completed',
          style: TextStyle(fontWeight: FontWeight.w800),
        ),
        actions: [
          IconButton(
            tooltip: 'Sign out',
            onPressed: () => notifier.signOut(),
            icon: const Icon(Icons.logout_rounded),
          ),
        ],
      ),
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            Container(
              padding: const EdgeInsets.all(24),
              decoration: BoxDecoration(
                color: Colors.white,
                borderRadius: BorderRadius.circular(22),
                border: Border.all(color: const Color(0xFF86EFAC), width: 2),
              ),
              child: Column(
                children: [
                  const CircleAvatar(
                    radius: 38,
                    backgroundColor: Color(0xFFDCFCE7),
                    child: Icon(
                      Icons.verified_rounded,
                      color: Color(0xFF16A34A),
                      size: 46,
                    ),
                  ),
                  const SizedBox(height: 14),
                  const Text(
                    'Contract Paid in Full',
                    key: Key('completed_banner_title'),
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 24,
                      fontWeight: FontWeight.w900,
                      color: Color(0xFF14532D),
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    contract == null
                        ? 'Congratulations! Your smartphone financing contract is complete.'
                        : 'Congratulations ${contract.customerName}! ${contract.deviceModel} (${contract.contractReference}) is now 100% yours.',
                    textAlign: TextAlign.center,
                    style: const TextStyle(
                      fontSize: 15,
                      color: Color(0xFF334155),
                    ),
                  ),
                  const SizedBox(height: 18),
                  const ClipRRect(
                    borderRadius: BorderRadius.all(Radius.circular(8)),
                    child: LinearProgressIndicator(
                      value: 1.0,
                      minHeight: 12,
                      valueColor:
                          AlwaysStoppedAnimation<Color>(Color(0xFF16A34A)),
                    ),
                  ),
                  const SizedBox(height: 16),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceAround,
                    children: [
                      Column(
                        children: [
                          const Text(
                            'Remaining Balance',
                            style: TextStyle(
                                color: Color(0xFF64748B), fontSize: 12),
                          ),
                          const SizedBox(height: 4),
                          Text(
                            fmt.format(0),
                            style: const TextStyle(
                              fontWeight: FontWeight.w900,
                              fontSize: 20,
                              color: Color(0xFF166534),
                            ),
                          ),
                        ],
                      ),
                      const Column(
                        children: [
                          Text(
                            'Remaining Weeks',
                            style: TextStyle(
                                color: Color(0xFF64748B), fontSize: 12),
                          ),
                          SizedBox(height: 4),
                          Text(
                            '0 Weeks',
                            style: TextStyle(
                              fontWeight: FontWeight.w900,
                              fontSize: 20,
                              color: Color(0xFF166534),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: 16),
            // Payment controls explicitly disabled on completed contracts.
            FilledButton.icon(
              key: const Key('completed_disabled_payment_btn'),
              onPressed: null,
              icon: const Icon(Icons.check_circle_outline_rounded),
              label: const Text('All Payments Completed'),
            ),
            const SizedBox(height: 16),
            Card(
              elevation: 0,
              color: Colors.white,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(18),
                side: const BorderSide(color: Color(0xFFBBF7D0)),
              ),
              child: Padding(
                padding: const EdgeInsets.all(18),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Icon(
                          state.uninstallReleased
                              ? Icons.no_encryption_gmailerrorred_rounded
                              : Icons.lock_open_rounded,
                          color: const Color(0xFF166534),
                        ),
                        const SizedBox(width: 8),
                        const Expanded(
                          child: Text(
                            'Device Protection Released',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w800,
                              color: Color(0xFF14532D),
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    Text(
                      state.uninstallReleased
                          ? 'Uninstall protection, factory reset restriction, and Device Owner locks have been cleared. You can now freely uninstall PayPulse from Android Settings.'
                          : 'Tap below to finalize Device Owner release and enable app uninstallation.',
                      style: const TextStyle(color: Color(0xFF475569)),
                    ),
                    const SizedBox(height: 14),
                    OutlinedButton.icon(
                      key: const Key('release_uninstall_button'),
                      onPressed: () => notifier.releaseDeviceOnCompletion(),
                      icon: const Icon(Icons.delete_forever_outlined),
                      label: Text(
                        state.uninstallReleased
                            ? 'Uninstall Enabled (Verify Release)'
                            : 'Enable App Uninstall',
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
