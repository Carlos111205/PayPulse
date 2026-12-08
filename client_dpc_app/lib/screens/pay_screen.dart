import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../state/device_controller.dart';

/// Customer "pay now" path. Must remain reachable even when the device is
/// locked, so the customer can restore service.
class PayScreen extends StatefulWidget {
  const PayScreen({super.key, required this.controller});

  final DeviceController controller;

  @override
  State<PayScreen> createState() => _PayScreenState();
}

class _PayScreenState extends State<PayScreen> {
  final TextEditingController _amountController = TextEditingController();
  final TextEditingController _msisdnController = TextEditingController();
  final TextEditingController _emailController = TextEditingController();
  PaymentInitiation? _result;
  bool _submitting = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final due = widget.controller.lease?.amountDue?.amount;
    if (due != null && due.isNotEmpty) {
      _amountController.text = due;
    }
  }

  @override
  void dispose() {
    _amountController.dispose();
    _msisdnController.dispose();
    _emailController.dispose();
    super.dispose();
  }

  Future<void> _pay() async {
    setState(() {
      _submitting = true;
      _error = null;
      _result = null;
    });
    final amount = num.tryParse(_amountController.text.trim());
    final result = await widget.controller.initiatePayment(
      amount: amount,
      msisdn: _msisdnController.text.trim(),
      email: _emailController.text.trim(),
    );
    if (!mounted) return;
    setState(() {
      _submitting = false;
      _result = result;
      if (result == null) {
        _error = widget.controller.lastError ?? 'Payment could not be initiated';
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListView(
      padding: const EdgeInsets.all(16),
      children: <Widget>[
        Text('Pay now', style: theme.textTheme.headlineSmall),
        const SizedBox(height: 8),
        const Text('Complete a mobile-money payment to keep your device unlocked.'),
        const SizedBox(height: 16),
        TextField(
          controller: _amountController,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: const InputDecoration(
            labelText: 'Amount',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _msisdnController,
          keyboardType: TextInputType.phone,
          decoration: const InputDecoration(
            labelText: 'Mobile number (MSISDN)',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _emailController,
          keyboardType: TextInputType.emailAddress,
          decoration: const InputDecoration(
            labelText: 'Email (optional)',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 16),
        FilledButton.icon(
          onPressed: _submitting ? null : _pay,
          icon: _submitting
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.payment),
          label: Text(_submitting ? 'Initiating…' : 'Initiate payment'),
        ),
        if (_error != null) ...<Widget>[
          const SizedBox(height: 16),
          Text(_error!, style: TextStyle(color: theme.colorScheme.error)),
        ],
        if (_result != null) ...<Widget>[
          const SizedBox(height: 16),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text('Payment initiated', style: theme.textTheme.titleMedium),
                  const SizedBox(height: 8),
                  if (_result!.reference != null)
                    Text('Reference: ${_result!.reference}'),
                  if (_result!.status != null) Text('Status: ${_result!.status}'),
                  if (_result!.instructions != null) ...<Widget>[
                    const SizedBox(height: 8),
                    Text(_result!.instructions!),
                  ],
                  if (_result!.browserUrl != null) ...<Widget>[
                    const SizedBox(height: 8),
                    SelectableText('Pay via browser: ${_result!.browserUrl}'),
                  ],
                  if (_result!.pollUrl != null) ...<Widget>[
                    const SizedBox(height: 4),
                    SelectableText('Poll URL: ${_result!.pollUrl}'),
                  ],
                  if (_result!.paymentId != null) ...<Widget>[
                    const SizedBox(height: 8),
                    Text(
                      'Payment id: ${_result!.paymentId}',
                      style: theme.textTheme.bodySmall,
                    ),
                  ],
                ],
              ),
            ),
          ),
        ],
        const SizedBox(height: 24),
        Text(
          'Use USSD ${widget.controller.lease?.ussdEcocash ?? '—'} (EcoCash) or '
          '${widget.controller.lease?.ussdInnbucks ?? '—'} (InnBucks) if you cannot pay online.',
          style: theme.textTheme.bodySmall,
        ),
        if (widget.controller.lastSyncAt != null)
          Text(
            'Rates and amounts verified at '
            '${DateFormat.yMMMd().add_jm().format(widget.controller.lastSyncAt!.toLocal())}',
            style: theme.textTheme.bodySmall,
          ),
      ],
    );
  }
}
