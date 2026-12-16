import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;

import '../auth/session.dart';
import '../util/format.dart';
import '../util/url_opener.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

class PaymentsScreen extends StatefulWidget {
  const PaymentsScreen({super.key});

  @override
  State<PaymentsScreen> createState() => _PaymentsScreenState();
}

class _PaymentsScreenState extends State<PaymentsScreen> {
  final _formKey = GlobalKey<FormState>();
  final _referenceLookup = TextEditingController();
  final _contractId = TextEditingController();
  final _amount = TextEditingController();
  final _payerMsisdn = TextEditingController();
  final _payerEmail = TextEditingController();
  String _currency = 'USD';

  bool _lookingUp = false;
  bool _busy = false;
  bool _simulating = false;
  Map<String, dynamic>? _matchedContract;
  Map<String, dynamic>? _result;
  String? _simMessage;

  @override
  void dispose() {
    _referenceLookup.dispose();
    _contractId.dispose();
    _amount.dispose();
    _payerMsisdn.dispose();
    _payerEmail.dispose();
    super.dispose();
  }

  Future<void> _lookupContract() async {
    final ref = _referenceLookup.text.trim();
    if (ref.isEmpty) {
      showMessage(context, 'Enter a contract reference (e.g. PP-2026-00001).',
          error: true);
      return;
    }
    setState(() => _lookingUp = true);
    try {
      final contract = await Session.instance.api.getContract(ref);
      if (!mounted) return;
      setState(() {
        _matchedContract = contract;
        _contractId.text = J.str(contract['id']);
        final inst = contract['installmentAmount'];
        if (inst != null) _amount.text = inst.toString();
        final cur = J.strOrNull(contract['currency']);
        if (cur == 'USD' || cur == 'ZIG') _currency = cur!;
        _lookingUp = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _lookingUp = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _result = null;
      _simMessage = null;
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

  Future<void> _simulateMockPay(String reference, String pollUrl) async {
    setState(() {
      _simulating = true;
      _simMessage = null;
    });
    try {
      final pollUri = Uri.parse(pollUrl);
      final mockUri = pollUri.replace(path: '/mock/pay', query: '');
      final resp = await http
          .post(
            mockUri,
            headers: {'Content-Type': 'application/json'},
            body: jsonEncode({'reference': reference}),
          )
          .timeout(const Duration(seconds: 10));
      if (!mounted) return;
      setState(() {
        _simulating = false;
        _simMessage = resp.statusCode >= 200 && resp.statusCode < 300
            ? 'Mock payment settled (webhook delivered).'
            : 'Mock payment HTTP ${resp.statusCode}: ${resp.body}';
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _simulating = false;
        _simMessage = 'Could not reach mock gateway: $e';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final pollUrl = J.strOrNull(_result?['pollUrl']);
    final ref = J.strOrNull(_result?['reference']);
    final isLocalMock = pollUrl != null &&
        (pollUrl.contains('localhost:8090') || pollUrl.contains('127.0.0.1:8090'));

    return SingleChildScrollView(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SectionCard(
            title: 'Find contract',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _referenceLookup,
                        onSubmitted: (_) => _lookupContract(),
                        decoration: const InputDecoration(
                          labelText: 'Contract reference',
                          hintText: 'PP-2026-00001',
                          prefixIcon: Icon(Icons.search),
                        ),
                      ),
                    ),
                    const SizedBox(width: 12),
                    SizedBox(
                      height: 48,
                      child: FilledButton.tonal(
                        onPressed: _lookingUp ? null : _lookupContract,
                        child: Text(_lookingUp ? 'Loading…' : 'Load'),
                      ),
                    ),
                  ],
                ),
                if (_matchedContract != null) ...[
                  const SizedBox(height: 12),
                  Text(
                    '${J.str(_matchedContract!['customerName'])} · '
                    'Status: ${J.str(_matchedContract!['status'])} · '
                    'Balance: ${Fmt.money(_matchedContract!['principalBalance'], J.strOrNull(_matchedContract!['currency']))}',
                    style: Theme.of(context).textTheme.bodyMedium,
                  ),
                ],
              ],
            ),
          ),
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
                      hintText: '+263771234567',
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
          if (_result != null)
            _PaymentResultCard(
              result: _result!,
              trailing: isLocalMock && ref != null
                  ? FilledButton.tonalIcon(
                      onPressed: _simulating
                          ? null
                          : () => _simulateMockPay(ref, pollUrl),
                      icon: const Icon(Icons.check_circle_outline),
                      label: Text(_simulating
                          ? 'Confirming…'
                          : 'Confirm via local mock'),
                    )
                  : null,
              simMessage: _simMessage,
            ),
        ],
      ),
    );
  }

  String? _required(String? v) =>
      (v == null || v.trim().isEmpty) ? 'Required' : null;
}

class _PaymentResultCard extends StatelessWidget {
  const _PaymentResultCard({
    required this.result,
    this.trailing,
    this.simMessage,
  });

  final Map<String, dynamic> result;
  final Widget? trailing;
  final String? simMessage;

  @override
  Widget build(BuildContext context) {
    final browserUrl = J.strOrNull(result['browserUrl']);
    final pollUrl = J.strOrNull(result['pollUrl']);
    return SectionCard(
      title: 'Payment instructions',
      trailing: trailing,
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
          if (browserUrl != null) ...[
            KeyValue(label: 'Checkout URL', value: browserUrl),
            const SizedBox(height: 8),
            Align(
              alignment: Alignment.centerLeft,
              child: FilledButton.tonalIcon(
                onPressed: () => openExternalUrl(browserUrl),
                icon: const Icon(Icons.open_in_new),
                label: const Text('Open Checkout Link'),
              ),
            ),
          ],
          if (pollUrl != null) KeyValue(label: 'Poll URL', value: pollUrl),
          if (simMessage != null) ...[
            const SizedBox(height: 8),
            Text(simMessage!, style: Theme.of(context).textTheme.bodySmall),
          ],
        ],
      ),
    );
  }
}
