import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../auth/session.dart';
import '../util/file_picker.dart';
import '../util/format.dart';
import '../widgets/async_view.dart';
import '../widgets/common.dart';
import '../widgets/customer_kyc_card.dart';

class ContractsScreen extends StatelessWidget {
  const ContractsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return DefaultTabController(
      length: 2,
      child: Column(
        children: [
          const TabBar(
            tabs: [
              Tab(text: 'Create contract', icon: Icon(Icons.add_circle_outline)),
              Tab(text: 'Lookup & provisioning', icon: Icon(Icons.search)),
            ],
          ),
          const Expanded(
            child: TabBarView(
              children: [
                _CreateContractTab(),
                _LookupTab(),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _CreateContractTab extends StatefulWidget {
  const _CreateContractTab();

  @override
  State<_CreateContractTab> createState() => _CreateContractTabState();
}

class _CreateContractTabState extends State<_CreateContractTab> {
  final _formKey = GlobalKey<FormState>();

  final _customerFullName = TextEditingController();
  final _nationalIdNumber = TextEditingController();
  final _phoneNumber = TextEditingController();
  final _altPhoneNumber = TextEditingController();
  final _residentialAddress = TextEditingController();
  final _guarantorName = TextEditingController();
  final _guarantorPhone = TextEditingController();
  final _deviceImei = TextEditingController();
  final _deviceSerialNumber = TextEditingController();
  final _deviceModel = TextEditingController();
  final _manufacturer = TextEditingController();
  final _devicePrice = TextEditingController();
  final _planId = TextEditingController();
  final _consentVersion = TextEditingController();

  DateTime? _firstDueDate;
  PickedDocument? _selectedIdDoc;
  bool _busy = false;
  List<Map<String, dynamic>> _plans = const [];
  String? _selectedPlanId;
  Map<String, dynamic>? _created;

  @override
  void initState() {
    super.initState();
    _loadPlans();
  }

  Future<void> _loadPlans() async {
    try {
      final plans = await Session.instance.api.activePlans();
      if (!mounted) return;
      setState(() {
        _plans = plans;
        if (_plans.isNotEmpty && _selectedPlanId == null) {
          _selectedPlanId = J.strOrNull(_plans.first['id']);
          _planId.text = _selectedPlanId ?? '';
        }
      });
    } catch (_) {
      // Fall back to manual UUID entry when plans endpoint is unavailable.
    }
  }

  @override
  void dispose() {
    for (final c in [
      _customerFullName,
      _nationalIdNumber,
      _phoneNumber,
      _altPhoneNumber,
      _residentialAddress,
      _guarantorName,
      _guarantorPhone,
      _deviceImei,
      _deviceSerialNumber,
      _deviceModel,
      _manufacturer,
      _devicePrice,
      _planId,
      _consentVersion,
    ]) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _pickDueDate() async {
    final now = DateTime.now();
    final picked = await showDatePicker(
      context: context,
      initialDate: _firstDueDate ?? now.add(const Duration(days: 30)),
      firstDate: now.subtract(const Duration(days: 1)),
      lastDate: now.add(const Duration(days: 365 * 5)),
    );
    if (picked != null) setState(() => _firstDueDate = picked);
  }

  Future<void> _attachIdDocument() async {
    try {
      final doc = await pickIdDocument();
      if (doc == null || !mounted) return;
      if (doc.bytes.length > 5 * 1024 * 1024) {
        showMessage(
          context,
          'National ID file must be 5 MB or smaller.',
          error: true,
        );
        return;
      }
      setState(() => _selectedIdDoc = doc);
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    if (_firstDueDate == null) {
      showMessage(context, 'Please choose a first due date.', error: true);
      return;
    }
    setState(() {
      _busy = true;
      _created = null;
    });
    final body = <String, dynamic>{
      'customerFullName': _customerFullName.text.trim(),
      'nationalIdNumber': _nationalIdNumber.text.trim(),
      'phoneNumber': _phoneNumber.text.trim(),
      'deviceImei': _deviceImei.text.trim(),
      'devicePrice': J.numOrNull(_devicePrice.text) ?? _devicePrice.text.trim(),
      'planId': (_selectedPlanId ?? _planId.text).trim(),
      'firstDueDate': Fmt.isoDateTime(DateTime.utc(
          _firstDueDate!.year, _firstDueDate!.month, _firstDueDate!.day)),
    };
    void addOpt(String key, TextEditingController c) {
      final value = c.text.trim();
      if (value.isNotEmpty) body[key] = value;
    }

    addOpt('altPhoneNumber', _altPhoneNumber);
    addOpt('residentialAddress', _residentialAddress);
    addOpt('guarantorName', _guarantorName);
    addOpt('guarantorPhone', _guarantorPhone);
    addOpt('deviceSerialNumber', _deviceSerialNumber);
    addOpt('deviceModel', _deviceModel);
    addOpt('manufacturer', _manufacturer);
    addOpt('consentVersion', _consentVersion);

    try {
      final created = await Session.instance.api.createContract(body);
      final customerId = J.strOrNull(created['customerId']);
      String message =
          'Contract ${J.str(created['contractReference'], '')} created.';
      if (_selectedIdDoc != null && customerId != null) {
        try {
          await Session.instance.api.uploadCustomerIdDocument(
            customerId,
            fileName: _selectedIdDoc!.fileName,
            contentType: _selectedIdDoc!.contentType,
            bytes: _selectedIdDoc!.bytes,
          );
          message = '$message National ID uploaded.';
        } catch (uploadErr) {
          message =
              '$message Note: ID upload failed (${describeError(uploadErr)}).';
        }
      }
      if (!mounted) return;
      setState(() {
        _created = created;
        _selectedIdDoc = null;
        _busy = false;
      });
      showMessage(context, message);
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
      child: Form(
        key: _formKey,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            SectionCard(
              title: 'Customer',
              child: Column(
                children: [
                  _field(_customerFullName, 'Customer full name *', required: true),
                  _field(
                    _nationalIdNumber,
                    'National ID number *',
                    required: true,
                    hint: 'e.g. 63-1234567A42',
                    validator: (v) {
                      final raw = (v ?? '').trim();
                      if (raw.isEmpty) return 'Required';
                      final compact =
                          raw.toUpperCase().replaceAll(RegExp(r'[^0-9A-Z]'), '');
                      if (!RegExp(r'^\d{2}\d{6,7}[A-Z]\d{2}$')
                          .hasMatch(compact)) {
                        return 'Enter a valid Zimbabwe National ID (e.g. 63-1234567A42)';
                      }
                      return null;
                    },
                  ),
                  _field(_phoneNumber, 'Phone number *',
                      required: true, hint: '+263771234567'),
                  _field(_altPhoneNumber, 'Alt phone number'),
                  _field(_residentialAddress, 'Residential address'),
                  _field(_guarantorName, 'Guarantor name'),
                  _field(_guarantorPhone, 'Guarantor phone'),
                  const Divider(height: 20),
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          _selectedIdDoc == null
                              ? 'National ID copy (JPG, PNG, WEBP, or PDF for fraud prevention)'
                              : 'Attached: ${_selectedIdDoc!.fileName} (${(_selectedIdDoc!.bytes.length / 1024).toStringAsFixed(1)} KB)',
                        ),
                      ),
                      const SizedBox(width: 12),
                      OutlinedButton.icon(
                        key: const Key('attach_national_id_btn'),
                        onPressed: _busy ? null : _attachIdDocument,
                        icon: const Icon(Icons.badge_outlined),
                        label: Text(_selectedIdDoc == null
                            ? 'Upload National ID'
                            : 'Change file'),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            SectionCard(
              title: 'Device',
              child: Column(
                children: [
                  _field(
                    _deviceImei,
                    'Device IMEI *',
                    required: true,
                    hint: '15-digit IMEI (dial *#06#)',
                    validator: (v) {
                      final raw = (v ?? '').trim();
                      if (raw.isEmpty) return 'Required';
                      if (!_isValidImei(raw)) {
                        return 'IMEI must be a valid 15-digit number (Luhn check failed)';
                      }
                      return null;
                    },
                  ),
                  _field(_deviceSerialNumber, 'Device serial number'),
                  _field(_deviceModel, 'Device model'),
                  _field(_manufacturer, 'Manufacturer'),
                  _field(_devicePrice, 'Device price *',
                      required: true, number: true),
                ],
              ),
            ),
            SectionCard(
              title: 'Plan & schedule',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (_plans.isNotEmpty) ...[
                    DropdownButtonFormField<String>(
                      initialValue: _selectedPlanId,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'Financing plan *',
                      ),
                      items: [
                        for (final p in _plans)
                          DropdownMenuItem(
                            value: J.str(p['id']),
                            child: Text(
                              '${J.str(p['name'])} (${J.str(p['currency'])} · '
                              '${Fmt.int(p['termInstallments'])} × ${J.str(p['frequency'])})',
                            ),
                          ),
                      ],
                      onChanged: (v) => setState(() {
                        _selectedPlanId = v;
                        if (v != null) _planId.text = v;
                      }),
                      validator: (v) =>
                          (v == null || v.isEmpty) ? 'Select a plan' : null,
                    ),
                    const SizedBox(height: 12),
                  ] else
                    _field(_planId, 'Plan ID (UUID) *', required: true),
                  const SizedBox(height: 4),
                  InkWell(
                    onTap: _pickDueDate,
                    child: InputDecorator(
                      decoration: const InputDecoration(
                        labelText: 'First due date *',
                        prefixIcon: Icon(Icons.event),
                      ),
                      child: Text(
                        _firstDueDate == null
                            ? 'Select a date'
                            : Fmt.isoDate(_firstDueDate!),
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                  _field(_consentVersion, 'Consent version'),
                ],
              ),
            ),
            FilledButton.icon(
              onPressed: _busy ? null : _submit,
              icon: _busy
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.save_outlined),
              label: Text(_busy ? 'Creating…' : 'Create contract'),
            ),
            if (_created != null) ...[
              const SizedBox(height: 16),
              _ContractSummaryCard(contract: _created!),
              if (J.strOrNull(_created!['customerId']) != null) ...[
                const SizedBox(height: 12),
                CustomerKycCard(
                  customerId: J.str(_created!['customerId']),
                ),
              ],
            ],
          ],
        ),
      ),
    );
  }

  Widget _field(
    TextEditingController controller,
    String label, {
    bool required = false,
    bool number = false,
    String? hint,
    String? Function(String?)? validator,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: TextFormField(
        controller: controller,
        keyboardType: number
            ? const TextInputType.numberWithOptions(decimal: true)
            : TextInputType.text,
        decoration: InputDecoration(labelText: label, hintText: hint),
        validator: validator ??
            (required
                ? (v) => (v == null || v.trim().isEmpty) ? 'Required' : null
                : null),
      ),
    );
  }

  static bool _isValidImei(String raw) {
    final digits = raw.replaceAll(RegExp(r'\D'), '');
    if (digits.length != 15) return false;
    var sum = 0;
    var doubleDigit = false;
    for (var i = digits.length - 1; i >= 0; i--) {
      var d = digits.codeUnitAt(i) - 48;
      if (doubleDigit) {
        d *= 2;
        if (d > 9) d -= 9;
      }
      sum += d;
      doubleDigit = !doubleDigit;
    }
    return sum % 10 == 0;
  }
}

class _LookupTab extends StatefulWidget {
  const _LookupTab();

  @override
  State<_LookupTab> createState() => _LookupTabState();
}

class _LookupTabState extends State<_LookupTab> {
  final _ref = TextEditingController();
  final _traceQuery = TextEditingController();
  bool _busy = false;
  bool _tracing = false;
  Object? _error;
  Map<String, dynamic>? _contract;
  List<Map<String, dynamic>> _tracedCustomers = const [];

  @override
  void dispose() {
    _ref.dispose();
    _traceQuery.dispose();
    super.dispose();
  }

  Future<void> _trace() async {
    final q = _traceQuery.text.trim();
    if (q.isEmpty) {
      showMessage(context, 'Enter a National ID, phone, name, or IMEI.', error: true);
      return;
    }
    setState(() {
      _tracing = true;
      _error = null;
    });
    try {
      final results = await Session.instance.api.traceCustomers(q);
      if (!mounted) return;
      setState(() {
        _tracedCustomers = results;
        _tracing = false;
      });
      if (results.isEmpty) {
        showMessage(context, 'No matching client records found.');
      }
    } catch (e) {
      if (!mounted) return;
      setState(() => _tracing = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _lookup() async {
    final ref = _ref.text.trim();
    if (ref.isEmpty) {
      showMessage(context, 'Enter a contract reference.', error: true);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final contract = await Session.instance.api.getContract(ref);
      if (!mounted) return;
      setState(() {
        _contract = contract;
        _busy = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e;
        _contract = null;
        _busy = false;
      });
    }
  }

  Future<void> _showQr() async {
    final contractId = J.strOrNull(_contract?['id']);
    if (contractId == null) return;
    setState(() => _busy = true);
    try {
      final qr = await Session.instance.api.provisioningQr(contractId);
      if (!mounted) return;
      setState(() => _busy = false);
      final payload = J.str(qr['qrPayload']);
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Provisioning QR'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                QrImageView(data: payload, size: 240),
                const SizedBox(height: 12),
                SelectableText(payload, style: const TextStyle(fontSize: 12)),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Close'),
            ),
          ],
        ),
      );
    } catch (e) {
      if (!mounted) return;
      setState(() => _busy = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  Future<void> _mintToken() async {
    final contractId = J.strOrNull(_contract?['id']);
    if (contractId == null) return;
    setState(() => _busy = true);
    try {
      final token = await Session.instance.api.mintEnrollmentToken(contractId);
      if (!mounted) return;
      setState(() => _busy = false);
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Enrollment token'),
          content: SelectableText(
            token.entries.map((e) => '${e.key}: ${e.value}').join('\n'),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Close'),
            ),
          ],
        ),
      );
    } catch (e) {
      if (!mounted) return;
      setState(() => _busy = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    final contractId = J.strOrNull(_contract?['id']);
    return SingleChildScrollView(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SectionCard(
            title: 'Find a contract',
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: TextField(
                    controller: _ref,
                    onSubmitted: (_) => _lookup(),
                    decoration: const InputDecoration(
                      labelText: 'Contract reference',
                      prefixIcon: Icon(Icons.tag),
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                FilledButton(
                  onPressed: _busy ? null : _lookup,
                  child: const Text('Lookup'),
                ),
              ],
            ),
          ),
          if (_error != null)
            SectionCard(
              child: ErrorView(message: describeError(_error), onRetry: _lookup),
            ),
          if (_contract != null) ...[
            _ContractSummaryCard(
              contract: _contract!,
              trailing: Wrap(
                spacing: 8,
                children: [
                  OutlinedButton.icon(
                    onPressed: _busy || contractId == null ? null : _showQr,
                    icon: const Icon(Icons.qr_code_2),
                    label: const Text('Provisioning QR'),
                  ),
                  OutlinedButton.icon(
                    onPressed: _busy || contractId == null ? null : _mintToken,
                    icon: const Icon(Icons.key_outlined),
                    label: const Text('Mint enrollment token'),
                  ),
                ],
              ),
            ),
            if (J.strOrNull(_contract!['customerId']) != null)
              CustomerKycCard(
                customerId: J.str(_contract!['customerId']),
              ),
          ],
          SectionCard(
            title: 'Client Fraud Trace & National ID Upload',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(
                      child: TextField(
                        key: const Key('trace_client_field'),
                        controller: _traceQuery,
                        onSubmitted: (_) => _trace(),
                        decoration: const InputDecoration(
                          labelText: 'National ID, Phone, Name, IMEI, or Contract Ref',
                          prefixIcon: Icon(Icons.person_search),
                        ),
                      ),
                    ),
                    const SizedBox(width: 12),
                    FilledButton.icon(
                      key: const Key('trace_client_button'),
                      onPressed: _tracing ? null : _trace,
                      icon: const Icon(Icons.search),
                      label: Text(_tracing ? 'Searching…' : 'Trace Client'),
                    ),
                  ],
                ),
                for (final t in _tracedCustomers) ...[
                  const SizedBox(height: 12),
                  CustomerKycCard(
                    customerId: J.str(t['customerId']),
                    initialTrace: t,
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _ContractSummaryCard extends StatelessWidget {
  const _ContractSummaryCard({required this.contract, this.trailing});

  final Map<String, dynamic> contract;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final currency = J.strOrNull(contract['currency']);
    return SectionCard(
      title: 'Contract ${J.str(contract['contractReference'], '')}',
      trailing: trailing,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          KeyValue(label: 'Status', value: J.str(contract['status'], '—')),
          KeyValue(
              label: 'Currency', value: currency ?? '—'),
          KeyValue(
              label: 'Total price', value: Fmt.money(contract['totalPrice'], currency)),
          KeyValue(
              label: 'Deposit paid', value: Fmt.money(contract['depositPaid'], currency)),
          KeyValue(
              label: 'Financed amount',
              value: Fmt.money(contract['financedAmount'], currency)),
          KeyValue(
              label: 'Principal balance',
              value: Fmt.money(contract['principalBalance'], currency)),
          KeyValue(
              label: 'Installment amount',
              value: Fmt.money(contract['installmentAmount'], currency)),
          KeyValue(
              label: 'Repayment frequency',
              value: J.str(contract['repaymentFrequency'], '—')),
          KeyValue(
              label: 'Term installments',
              value: Fmt.int(contract['termInstallments'])),
          KeyValue(
              label: 'Next due date', value: Fmt.date(contract['nextDueDate'])),
          KeyValue(label: 'Customer', value: J.str(contract['customerName'], '—')),
          KeyValue(label: 'Device IMEI', value: J.str(contract['deviceImei'], '—')),
        ],
      ),
    );
  }
}
