import 'dart:async';

import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/device_protection.dart';
import '../util/format.dart';
import '../util/url_opener.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';

/// Self-service portal for financing customers: view device/contract balance,
/// installment schedule, and pay from anywhere via Pesepay.
class CustomerPortalScreen extends StatefulWidget {
  const CustomerPortalScreen({super.key});

  @override
  State<CustomerPortalScreen> createState() => _CustomerPortalScreenState();
}

class _CustomerPortalScreenState extends State<CustomerPortalScreen> {
  bool _loading = true;
  Object? _error;
  Map<String, dynamic> _portfolio = const {};
  final Map<String, TextEditingController> _amountCtrls = {};
  final Map<String, TextEditingController> _emailCtrls = {};
  final Map<String, TextEditingController> _msisdnCtrls = {};
  final Map<String, String> _gateways = {};
  String? _payingContractId;
  Map<String, dynamic>? _activePayment;
  String? _activePaymentContractId;
  Timer? _pollTimer;
  bool _checkingStatus = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    for (final c in _amountCtrls.values) {
      c.dispose();
    }
    for (final c in _emailCtrls.values) {
      c.dispose();
    }
    for (final c in _msisdnCtrls.values) {
      c.dispose();
    }
    super.dispose();
  }

  TextEditingController _amountCtrl(String contractId, dynamic defaultVal) {
    return _amountCtrls.putIfAbsent(contractId, () {
      final ctrl = TextEditingController();
      if (defaultVal != null) ctrl.text = defaultVal.toString();
      return ctrl;
    });
  }

  TextEditingController _emailCtrl(String contractId) {
    return _emailCtrls.putIfAbsent(contractId, TextEditingController.new);
  }

  TextEditingController _msisdnCtrl(String contractId, String? defaultPhone) {
    return _msisdnCtrls.putIfAbsent(contractId, () {
      final ctrl = TextEditingController();
      if (defaultPhone != null) ctrl.text = defaultPhone;
      return ctrl;
    });
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      Map<String, dynamic> data;
      if (Session.instance.isClientRole && Session.instance.email != null) {
        final view = await Session.instance.api
            .clientContractByPhone(Session.instance.email!);
        data = {
          'customerId': view['customerId'],
          'fullName': view['customerName'],
          'phoneNumber': view['phoneE164'],
          'contracts': [
            {
              'id': view['contractId'],
              'contractReference': view['contractReference'],
              'status': view['status'],
              'currency': view['currency'],
              'totalPrice': view['totalPrice'],
              'depositPaid': view['depositPaid'],
              'financedAmount': view['financedAmount'],
              'amountPaid': view['amountPaid'],
              'principalBalance': view['remainingBalance'],
              'installmentAmount': view['installmentAmount'],
              'repaymentFrequency': view['repaymentFrequency'],
              'remainingWeeks': view['remainingWeeks'],
              'nextDueDate': view['nextDueDate'],
              'device': {
                'id': view['deviceId'],
                'model': view['deviceModel'],
                'manufacturer': view['manufacturer'],
                'imei': view['imei1'],
                'lockStatus': view['lockStatus'],
              },
              'installments': view['installments'] ?? const [],
              'payments': view['payments'] ?? const [],
            },
          ],
        };
      } else {
        data = await Session.instance.api.customerPortfolio();
      }
      if (!mounted) return;
      setState(() {
        _portfolio = data;
        _loading = false;
      });
      await _syncDeviceProtection(J.list(data['contracts']));
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e;
        _loading = false;
      });
    }
  }

  Future<void> _syncDeviceProtection(List<Map<String, dynamic>> contracts) async {
    if (contracts.isEmpty) return;
    final hasUnpaid = contracts.any((c) {
      final status = J.str(c['status']).toUpperCase();
      final bal = J.numOrNull(c['principalBalance']) ?? 0;
      return status != 'COMPLETED' && bal > 0;
    });
    if (hasUnpaid) {
      await DeviceProtection.enforceClientProtection();
    } else {
      await DeviceProtection.releaseClientProtection();
    }
  }

  Future<void> _initiatePayment(Map<String, dynamic> contract) async {
    final contractId = J.str(contract['id']);
    final amountText = _amountCtrl(contractId, null).text.trim();
    final amount = num.tryParse(amountText);
    if (amount == null || amount <= 0) {
      showMessage(context, 'Enter a valid positive amount.', error: true);
      return;
    }

    setState(() {
      _payingContractId = contractId;
    });

    final gateway = _gateways[contractId] ?? 'PESEPAY';
    final body = <String, dynamic>{
      'contractId': contractId,
      'amount': amount,
      'gateway': gateway,
    };
    final msisdn = _msisdnCtrl(contractId, null).text.trim();
    if (msisdn.isNotEmpty) {
      body['payerMsisdn'] = msisdn;
    }
    final email = _emailCtrl(contractId).text.trim();
    if (email.isNotEmpty) {
      body['payerEmail'] = email;
    }

    try {
      final res = Session.instance.isClientRole
          ? await Session.instance.api.clientInitiatePayment(body)
          : await Session.instance.api.customerInitiatePayment(body);
      if (!mounted) return;
      setState(() {
        _payingContractId = null;
        _activePayment = res;
        _activePaymentContractId = contractId;
      });
      final browserUrl = J.strOrNull(res['browserUrl']);
      if (browserUrl != null && browserUrl.isNotEmpty) {
        openExternalUrl(browserUrl);
      }
      _startPolling(J.strOrNull(res['paymentId']));
      showMessage(
        context,
        J.strOrNull(res['instructions']) ??
            'Payment initiated. Check your phone for the payment prompt.',
      );
    } catch (e) {
      if (!mounted) return;
      setState(() => _payingContractId = null);
      showMessage(context, describeError(e), error: true);
    }
  }

  void _startPolling(String? paymentId) {
    _pollTimer?.cancel();
    if (paymentId == null || paymentId.isEmpty) return;
    _pollTimer = Timer.periodic(const Duration(seconds: 5), (_) {
      _checkStatus(paymentId, silent: true);
    });
  }

  Future<void> _checkStatus(String paymentId, {bool silent = false}) async {
    if (_checkingStatus) return;
    setState(() => _checkingStatus = true);
    try {
      final res = Session.instance.isClientRole
          ? await Session.instance.api.clientPaymentStatus(paymentId)
          : await Session.instance.api.customerPaymentStatus(paymentId);
      if (!mounted) return;
      final status = J.str(res['status']);
      setState(() {
        _checkingStatus = false;
        if (_activePayment != null &&
            J.strOrNull(_activePayment!['paymentId']) == paymentId) {
          _activePayment = {
            ..._activePayment!,
            'status': status,
            'receiptNumber': res['receiptNumber'],
          };
        }
      });
      if (status == 'PAID' || status == 'SUCCESS') {
        _pollTimer?.cancel();
        showMessage(context, 'Payment confirmed! Your account has been updated.');
        await _load();
      } else if (status == 'FAILED' || status == 'CANCELLED' || status == 'EXPIRED') {
        _pollTimer?.cancel();
        showMessage(context, 'Payment was not completed ($status).', error: true);
      } else if (!silent) {
        showMessage(context, 'Current payment status: $status');
      }
    } catch (e) {
      if (!mounted) return;
      setState(() => _checkingStatus = false);
      if (!silent) {
        showMessage(context, describeError(e), error: true);
      }
    }
  }

  Future<void> _confirmLogout() async {
    await Session.instance.logout();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final contracts = J.list(_portfolio['contracts']);
    final fullName =
        J.strOrNull(_portfolio['fullName']) ?? Session.instance.displayName;
    final phone = J.strOrNull(_portfolio['phoneNumber']) ?? '';

    return Scaffold(
      appBar: AppBar(
        title: const Text('PayPulse Client Portal'),
        actions: [
          IconButton(
            tooltip: 'Refresh',
            onPressed: _load,
            icon: const Icon(Icons.refresh),
          ),
          IconButton(
            tooltip: 'Sign out',
            onPressed: _confirmLogout,
            icon: const Icon(Icons.logout),
          ),
        ],
      ),
      body: AsyncView(
        loading: _loading,
        error: _error,
        onRetry: _load,
        child: RefreshIndicator(
          onRefresh: _load,
          child: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 860),
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  SectionCard(
                    child: Row(
                      children: [
                        CircleAvatar(
                          backgroundColor: theme.colorScheme.primaryContainer,
                          child: Icon(Icons.person_outline,
                              color: theme.colorScheme.onPrimaryContainer),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text('Welcome, $fullName',
                                  style: theme.textTheme.titleMedium),
                              if (phone.isNotEmpty)
                                Text(phone, style: theme.textTheme.bodySmall),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                  if (contracts.isEmpty)
                    const SectionCard(
                      title: 'No contracts found',
                      child: Text(
                          'There are no financing contracts linked to your account yet.'),
                    ),
                  for (final c in contracts) _buildContractCard(context, c),
                  SectionCard(
                    title: 'Emergency & Device Protection',
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        const Text(
                          'App uninstallation protection remains active until your device financing balance reaches zero.',
                        ),
                        const SizedBox(height: 10),
                        OutlinedButton.icon(
                          key: const Key('portal_emergency_call_btn'),
                          onPressed: () => openExternalUrl('tel:+263774664666'),
                          icon: const Icon(Icons.emergency_outlined,
                              color: Colors.red),
                          label: const Text('Emergency Call (+263774664666)'),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildContractCard(BuildContext context, Map<String, dynamic> c) {
    final theme = Theme.of(context);
    final contractId = J.str(c['id']);
    final ref = J.str(c['contractReference'], '—');
    final currency = J.str(c['currency'], 'USD');
    final status = J.str(c['status'], '—');
    final balance = c['principalBalance'];
    final totalPrice = c['totalPrice'];
    final financedAmount = c['financedAmount'];
    final installment = c['installmentAmount'];
    final remainingWeeks = J.numOrNull(c['remainingWeeks'])?.toInt();
    final num totalVal = J.numOrNull(totalPrice) ?? J.numOrNull(financedAmount) ?? 0;
    final num balVal = J.numOrNull(balance) ?? 0;
    final num paidVal = J.numOrNull(c['amountPaid']) ??
        ((totalVal - balVal) > 0 ? (totalVal - balVal) : 0);
    final double progressRatio =
        totalVal > 0 ? (paidVal / totalVal).clamp(0.0, 1.0).toDouble() : (balVal <= 0 ? 1.0 : 0.0);
    final device = J.map(c['device']);
    final deviceLabel = [
      J.strOrNull(device['manufacturer']),
      J.strOrNull(device['model']),
    ].whereType<String>().where((s) => s.isNotEmpty).join(' ');
    final lockStatus = J.str(device['lockStatus'], '—');
    final installments = J.list(c['installments']);
    final payments = J.list(c['payments']);
    final isSettled = (J.numOrNull(balance) ?? 0) <= 0;

    final defaultPay = () {
      final bal = J.numOrNull(balance) ?? 0;
      final inst = J.numOrNull(installment) ?? 0;
      if (bal <= 0) return 0;
      if (inst > 0 && inst < bal) return inst;
      return bal;
    }();
    final amountCtrl = _amountCtrl(contractId, defaultPay);
    final emailCtrl = _emailCtrl(contractId);
    final msisdnCtrl =
        _msisdnCtrl(contractId, J.strOrNull(_portfolio['phoneNumber']));
    final selectedGateway = _gateways[contractId] ?? 'PESEPAY';
    final isPayingThis = _payingContractId == contractId;
    final showActivePayment =
        _activePayment != null && _activePaymentContractId == contractId;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionCard(
          title: 'Contract $ref',
          trailing: Chip(
            visualDensity: VisualDensity.compact,
            label: Text(lockStatus),
            backgroundColor: lockStatus == 'LOCKED'
                ? theme.colorScheme.errorContainer
                : theme.colorScheme.secondaryContainer,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              KeyValue(
                label: 'Device',
                value: deviceLabel.isEmpty ? 'Financed device' : deviceLabel,
              ),
              KeyValue(label: 'IMEI', value: J.str(device['imei'], '—')),
              KeyValue(label: 'Contract status', value: status),
              KeyValue(
                label: 'Remaining balance',
                value: Fmt.money(balance, currency),
              ),
              if (remainingWeeks != null)
                KeyValue(
                  label: 'Remaining duration',
                  value: remainingWeeks == 1
                      ? '1 Week Remaining'
                      : '$remainingWeeks Weeks Remaining',
                ),
              KeyValue(
                label: 'Installment',
                value:
                    '${Fmt.money(installment, currency)} (${J.str(c['repaymentFrequency'], '—')})',
              ),
              KeyValue(
                label: 'Next due date',
                value: Fmt.date(c['nextDueDate']),
              ),
              if (totalVal > 0) ...[
                const SizedBox(height: 10),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Text(
                      'Paid ${Fmt.money(paidVal, currency)} of ${Fmt.money(totalVal, currency)}',
                      style: theme.textTheme.bodySmall,
                    ),
                    Text(
                      '${(progressRatio * 100).round()}%',
                      style: theme.textTheme.labelMedium?.copyWith(
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                ClipRRect(
                  borderRadius: BorderRadius.circular(6),
                  child: LinearProgressIndicator(
                    value: progressRatio,
                    minHeight: 10,
                  ),
                ),
              ],
              if (!isSettled) ...[
                const Divider(height: 24),
                Text('Make a Payment (EcoCash / Paynow / Pesepay)',
                    style: theme.textTheme.titleSmall),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    if ((J.numOrNull(installment) ?? 0) > 0)
                      ActionChip(
                        label: Text(
                            'Installment (${Fmt.money(installment, currency)})'),
                        onPressed: () =>
                            amountCtrl.text = installment.toString(),
                      ),
                    ActionChip(
                      label: Text('Full balance (${Fmt.money(balance, currency)})'),
                      onPressed: () => amountCtrl.text = balance.toString(),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: selectedGateway,
                  decoration: const InputDecoration(
                    labelText: 'Payment Method',
                    prefixIcon: Icon(Icons.account_balance_wallet_outlined),
                  ),
                  items: const [
                    DropdownMenuItem(
                        value: 'PESEPAY',
                        child: Text('Pesepay Online (EcoCash / Cards / Bank)')),
                    DropdownMenuItem(
                        value: 'ECOCASH',
                        child: Text('EcoCash Direct (Paynow)')),
                    DropdownMenuItem(
                        value: 'PAYNOW', child: Text('Paynow Express')),
                  ],
                  onChanged: (v) {
                    if (v != null) {
                      setState(() => _gateways[contractId] = v);
                    }
                  },
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: msisdnCtrl,
                  keyboardType: TextInputType.phone,
                  decoration: const InputDecoration(
                    labelText: 'EcoCash / Mobile Number',
                    prefixIcon: Icon(Icons.phone_android_outlined),
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: amountCtrl,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(
                    labelText: 'Amount ($currency)',
                    prefixIcon: const Icon(Icons.attach_money),
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: emailCtrl,
                  keyboardType: TextInputType.emailAddress,
                  decoration: const InputDecoration(
                    labelText: 'Receipt email (optional)',
                    prefixIcon: Icon(Icons.email_outlined),
                  ),
                ),
                const SizedBox(height: 12),
                FilledButton.icon(
                  key: const Key('portal_make_payment_btn'),
                  onPressed:
                      isPayingThis ? null : () => _initiatePayment(c),
                  icon: isPayingThis
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.payment),
                  label: Text(
                      isPayingThis ? 'Sending Prompt…' : 'Make Payment'),
                ),
              ],
              if (showActivePayment) ...[
                const SizedBox(height: 16),
                Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: theme.colorScheme.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text('Checkout ready',
                          style: theme.textTheme.titleSmall),
                      const SizedBox(height: 6),
                      KeyValue(
                        label: 'Reference',
                        value: J.str(_activePayment!['reference'], '—'),
                      ),
                      KeyValue(
                        label: 'Status',
                        value: J.str(_activePayment!['status'], '—'),
                      ),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: [
                          if (J.strOrNull(_activePayment!['browserUrl']) !=
                              null)
                            FilledButton.icon(
                              onPressed: () => openExternalUrl(
                                  J.str(_activePayment!['browserUrl'])),
                              icon: const Icon(Icons.open_in_new),
                              label: const Text('Open Pesepay Checkout'),
                            ),
                          if (J.strOrNull(_activePayment!['paymentId']) != null)
                            OutlinedButton.icon(
                              onPressed: _checkingStatus
                                  ? null
                                  : () => _checkStatus(
                                      J.str(_activePayment!['paymentId'])),
                              icon: const Icon(Icons.sync),
                              label: Text(_checkingStatus
                                  ? 'Checking…'
                                  : 'Verify payment status'),
                            ),
                        ],
                      ),
                    ],
                  ),
                ),
              ],
              if (installments.isNotEmpty) ...[
                const Divider(height: 24),
                Text('Installment schedule',
                    style: theme.textTheme.titleSmall),
                InfoTable(
                  headers: const ['#', 'Due date', 'Amount', 'Paid', 'Status'],
                  rows: [
                    for (final s in installments)
                      [
                        J.str(s['installmentNumber']),
                        Fmt.date(s['dueDate']),
                        Fmt.money(s['amount'], currency),
                        Fmt.money(s['amountPaid'], currency),
                        J.str(s['status']),
                      ],
                  ],
                ),
              ],
              if (payments.isNotEmpty) ...[
                const Divider(height: 24),
                Text('Recent payments', style: theme.textTheme.titleSmall),
                InfoTable(
                  headers: const ['Reference', 'Amount', 'Gateway', 'Status'],
                  rows: [
                    for (final p in payments)
                      [
                        J.str(p['reference']),
                        Fmt.money(p['amount'], J.strOrNull(p['currency'])),
                        J.str(p['gateway']),
                        J.str(p['status']),
                      ],
                  ],
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }
}
