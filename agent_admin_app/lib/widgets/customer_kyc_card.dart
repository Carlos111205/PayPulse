import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../auth/session.dart';
import '../util/file_picker.dart';
import '../util/format.dart';
import 'async_view.dart';
import 'common.dart';

/// Shared KYC National ID document upload, preview, and fraud traceability card
/// used by both Field Agents (Contracts) and Admins (Contracts + Fleet Detail).
class CustomerKycCard extends StatefulWidget {
  const CustomerKycCard({
    super.key,
    required this.customerId,
    this.initialTrace,
    this.onUploaded,
  });

  final String customerId;
  final Map<String, dynamic>? initialTrace;
  final VoidCallback? onUploaded;

  @override
  State<CustomerKycCard> createState() => _CustomerKycCardState();
}

class _CustomerKycCardState extends State<CustomerKycCard> {
  bool _loading = false;
  bool _uploading = false;
  Map<String, dynamic> _trace = const {};
  Uint8List? _docBytes;
  String? _error;

  @override
  void initState() {
    super.initState();
    if (widget.initialTrace != null) {
      _trace = widget.initialTrace!;
      _maybeFetchImageBytes();
    } else {
      _load();
    }
  }

  @override
  void didUpdateWidget(covariant CustomerKycCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.customerId != widget.customerId) {
      _docBytes = null;
      _trace = widget.initialTrace ?? const {};
      _load();
    }
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res =
          await Session.instance.api.customerKycTrace(widget.customerId);
      if (!mounted) return;
      setState(() {
        _trace = res;
        _loading = false;
      });
      await _maybeFetchImageBytes();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = describeError(e);
      });
    }
  }

  Future<void> _maybeFetchImageBytes() async {
    final doc = J.map(_trace['idDocument']);
    if (!J.boolean(doc['hasIdDocument'])) return;
    final mime = J.str(doc['contentType']);
    if (!mime.startsWith('image/')) return;
    try {
      final bytes = await Session.instance.api
          .fetchCustomerIdDocumentBytes(widget.customerId);
      if (!mounted) return;
      setState(() => _docBytes = bytes);
    } catch (_) {
      // Ignore image preview failure; metadata & checksum remain shown.
    }
  }

  Future<void> _pickAndUpload() async {
    PickedDocument? picked;
    try {
      picked = await pickIdDocument();
    } catch (e) {
      if (!mounted) return;
      showMessage(context, describeError(e), error: true);
      return;
    }
    if (picked == null) return;
    if (picked.bytes.length > 5 * 1024 * 1024) {
      if (!mounted) return;
      showMessage(context, 'File must be 5 MB or smaller.', error: true);
      return;
    }
    setState(() => _uploading = true);
    try {
      await Session.instance.api.uploadCustomerIdDocument(
        widget.customerId,
        fileName: picked.fileName,
        contentType: picked.contentType,
        bytes: picked.bytes,
      );
      if (!mounted) return;
      setState(() {
        _uploading = false;
        _docBytes = picked!.contentType.startsWith('image/') ? picked.bytes : null;
      });
      showMessage(context, 'National ID document uploaded & logged.');
      await _load();
      widget.onUploaded?.call();
    } catch (e) {
      if (!mounted) return;
      setState(() => _uploading = false);
      showMessage(context, describeError(e), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final doc = J.map(_trace['idDocument']);
    final hasDoc = J.boolean(doc['hasIdDocument']);
    final contracts = J.list(_trace['contracts']);

    return SectionCard(
      title: 'Client Identity & Fraud Trace',
      trailing: FilledButton.tonalIcon(
        key: const Key('upload_national_id_button'),
        onPressed: _uploading ? null : _pickAndUpload,
        icon: _uploading
            ? const SizedBox(
                width: 16,
                height: 16,
                child: CircularProgressIndicator(strokeWidth: 2),
              )
            : const Icon(Icons.upload_file),
        label: Text(hasDoc ? 'Replace National ID' : 'Upload National ID'),
      ),
      child: _loading
          ? const Padding(
              padding: EdgeInsets.all(16),
              child: Center(child: CircularProgressIndicator()),
            )
          : _error != null
              ? Text(_error!, style: TextStyle(color: theme.colorScheme.error))
              : Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    KeyValue(
                        label: 'Customer',
                        value: J.str(_trace['fullName'], '—')),
                    KeyValue(
                        label: 'National ID',
                        value: J.str(_trace['nationalIdNumber'], '—')),
                    KeyValue(
                        label: 'Primary phone',
                        value: J.str(_trace['phoneNumber'], '—')),
                    KeyValue(
                        label: 'Alt phone',
                        value: J.str(_trace['altPhoneNumber'], '—')),
                    KeyValue(
                        label: 'Address',
                        value: J.str(_trace['residentialAddress'], '—')),
                    KeyValue(
                        label: 'Guarantor',
                        value: J.str(_trace['guarantorName'], '—')),
                    KeyValue(
                        label: 'Guarantor phone',
                        value: J.str(_trace['guarantorPhone'], '—')),
                    const Divider(height: 20),
                    KeyValue(
                      label: 'ID document status',
                      value: hasDoc
                          ? 'VERIFIED (${J.str(doc['fileName'], 'document')})'
                          : 'NOT UPLOADED — upload client ID photo or PDF',
                    ),
                    if (hasDoc) ...[
                      KeyValue(
                        label: 'File size & type',
                        value:
                            '${((J.numOrNull(doc['sizeBytes']) ?? 0) / 1024).toStringAsFixed(1)} KB • ${J.str(doc['contentType'], '—')}',
                      ),
                      KeyValue(
                          label: 'Document SHA-256',
                          value: J.str(doc['sha256'], '—')),
                      KeyValue(
                          label: 'Uploaded at',
                          value: Fmt.dateTime(doc['uploadedAt'])),
                    ],
                    if (_docBytes != null) ...[
                      const SizedBox(height: 12),
                      InkWell(
                        onTap: () => showDialog<void>(
                          context: context,
                          builder: (ctx) => Dialog(
                            child: InteractiveViewer(
                              child: Image.memory(_docBytes!, fit: BoxFit.contain),
                            ),
                          ),
                        ),
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(10),
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(maxHeight: 260),
                            child: Image.memory(_docBytes!, fit: BoxFit.contain),
                          ),
                        ),
                      ),
                    ],
                    if (contracts.isNotEmpty) ...[
                      const Divider(height: 20),
                      Text('Linked devices & trace history',
                          style: theme.textTheme.titleSmall),
                      const SizedBox(height: 6),
                      InfoTable(
                        headers: const [
                          'Contract',
                          'IMEI',
                          'Serial',
                          'Lock',
                          'Last GPS',
                        ],
                        rows: [
                          for (final c in contracts)
                            [
                              J.str(c['contractReference']),
                              J.str(c['imei1']),
                              J.str(c['serialNumber']),
                              J.str(c['lockStatus']),
                              (c['latitude'] != null && c['longitude'] != null)
                                  ? '${c['latitude']}, ${c['longitude']}'
                                  : '—',
                            ],
                        ],
                      ),
                    ],
                  ],
                ),
    );
  }
}
