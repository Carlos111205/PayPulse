import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

class PaymentsScreen extends StatefulWidget {
  const PaymentsScreen({super.key});

  @override
  State<PaymentsScreen> createState() => _PaymentsScreenState();
}

class _PaymentsScreenState extends State<PaymentsScreen> {
  final _formKey = GlobalKey<FormState>();
  final _contractId = TextEditingController();
  final _amount = TextEditingController();
  final _payerMsisdn = TextEditingController();
  final _payerEmail = TextEditingController();
  String _currency = 'USD';

  bool _busy = false;
  Map<String, dynamic>? _result;

  @override
  void dispose() {
    _contractId.dispose();
    _amount.dispose();
    _payerMsisdn.dispose();
    _payerEmail.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _result = null;
    });
    final body = <String, dynamic>{
      'contractId': _contractId.text.trim(),
      'amount': J.numOrNull(_amount.text) ?? _amount.text.trim(),
      'currency': _currency,
    };
    if (_payerMsisdn.text.trim().isNotEmpty) {
      body['payerMsisdn'] = _payerMsisdn.text.trim();
    }
    if (_payerEmail.text.trim().isNotEmpty) {
      body['payerEmail'] = _payerEmail.text.trim();
    }
    try {
      final result = await Session.instance.api.initiatePayment(body);
      if (!mounted) return;
      setState(() {
        _result = result;
        _busy = false;
      });
      showMessage(context, 'Payment initiated.');
    } catch (e) {
      if (!mounted) return;
      setState(() => _busy = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SectionCard(
            title: 'Initiate payment',
            child: Form(
              key: _formKey,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  TextFormField(
                    controller: _contractId,
                    decoration: const InputDecoration(
                      labelText: 'Contract ID (UUID) *',
                      prefixIcon: Icon(Icons.description_outlined),
                    ),
                    validator: _required,
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: TextFormField(
                          controller: _amount,
                          keyboardType: const TextInputType.numberWithOptions(
                              decimal: true),
                          decoration: const InputDecoration(
                            labelText: 'Amount *',
                            prefixIcon: Icon(Icons.attach_money),
                          ),
                          validator: _required,
                        ),
                      ),
                      const SizedBox(width: 12),
                      SizedBox(
                        width: 120,
                        child: DropdownButtonFormField<String>(
                          initialValue: _currency,
                          isExpanded: true,
                          decoration:
                              const InputDecoration(labelText: 'Currency *'),
                          items: const [
                            DropdownMenuItem(value: 'USD', child: Text('USD')),
                            DropdownMenuItem(value: 'ZIG', child: Text('ZIG')),
                          ],
                          onChanged: (v) =>
                              setState(() => _currency = v ?? 'USD'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    controller: _payerMsisdn,
                    keyboardType: TextInputType.phone,
                    decoration: const InputDecoration(
                      labelText: 'Payer MSISDN',
                      prefixIcon: Icon(Icons.phone_outlined),
                    ),
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    controller: _payerEmail,
                    keyboardType: TextInputType.emailAddress,
                    decoration: const InputDecoration(
                      labelText: 'Payer email',
                      prefixIcon: Icon(Icons.email_outlined),
                    ),
                  ),
                  const SizedBox(height: 16),
                  FilledButton.icon(
                    onPressed: _busy ? null : _submit,
                    icon: _busy
                        ? const SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.payments_outlined),
                    label: Text(_busy ? 'Initiating…' : 'Initiate payment'),
                  ),
                ],
              ),
            ),
          ),
          if (_result != null) _PaymentResultCard(result: _result!),
        ],
      ),
    );
  }

  String? _required(String? v) =>
      (v == null || v.trim().isEmpty) ? 'Required' : null;
}

class _PaymentResultCard extends StatelessWidget {
  const _PaymentResultCard({required this.result});

  final Map<String, dynamic> result;

  @override
  Widget build(BuildContext context) {
    final browserUrl = J.strOrNull(result['browserUrl']);
    final pollUrl = J.strOrNull(result['pollUrl']);
    return SectionCard(
      title: 'Payment instructions',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          KeyValue(
              label: 'Reference',
              value: J.str(result['reference'], '—')),
          KeyValue(
              label: 'Payment ID', value: J.str(result['paymentId'], '—')),
          KeyValue(label: 'Status', value: J.str(result['status'], '—')),
          KeyValue(
              label: 'Amount',
              value: Fmt.money(result['amount'], J.strOrNull(result['currency']))),
          KeyValue(label: 'Instructions', value: J.str(result['instructions'], '—')),
          if (browserUrl != null)
            KeyValue(label: 'Browser URL', value: browserUrl),
          if (pollUrl != null) KeyValue(label: 'Poll URL', value: pollUrl),
        ],
      ),
    );
  }
}
