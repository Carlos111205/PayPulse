import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../state/device_controller.dart';

/// Diagnostics: trusted clock vs server time, device-admin state and the lease
/// metadata used for offline enforcement.
class DiagnosticsScreen extends StatelessWidget {
  const DiagnosticsScreen({super.key, required this.controller});

  final DeviceController controller;

  @override
  Widget build(BuildContext context) {
    final dateFormat = DateFormat.yMMMd().add_jm();
    final trusted = controller.trustedNowMillis;
    final server = controller.serverEpochMillis;
    final drift = (trusted != null && server != null) ? trusted - server : null;

    String fmt(int? millis) =>
        millis == null ? '—' : dateFormat.format(DateTime.fromMillisecondsSinceEpoch(millis));

    return ListView(
      padding: const EdgeInsets.all(16),
      children: <Widget>[
        Text('Diagnostics', style: Theme.of(context).textTheme.headlineSmall),
        const SizedBox(height: 12),
        _Section(
          title: 'Trusted clock',
          rows: <MapEntry<String, String>>[
            MapEntry('Trusted now', fmt(trusted)),
            MapEntry('Server now', fmt(server)),
            MapEntry('Drift', drift == null ? '—' : '${drift ~/ 1000} s'),
            MapEntry('Auto time enabled', controller.autoTimeEnabled ? 'yes' : 'no'),
          ],
        ),
        const SizedBox(height: 12),
        _Section(
          title: 'Device protection',
          rows: <MapEntry<String, String>>[
            MapEntry('Device admin active', controller.adminActive ? 'yes' : 'no'),
            MapEntry('Device owner', controller.deviceOwner ? 'yes' : 'no'),
            MapEntry('Locked (offline)', controller.lockedOffline ? 'yes' : 'no'),
            MapEntry('Lock deadline', fmt(controller.lockDeadline?.millisecondsSinceEpoch)),
          ],
        ),
        const SizedBox(height: 12),
        _Section(
          title: 'Enrollment',
          rows: <MapEntry<String, String>>[
            MapEntry('Device id', controller.deviceId ?? '—'),
            MapEntry('Contract', controller.contractReference ?? '—'),
            MapEntry('IMEI', controller.imei ?? '—'),
            MapEntry('Lease kid', controller.leaseKid ?? '—'),
            MapEntry('Backend', controller.baseUrl),
            MapEntry('Last sync',
                controller.lastSyncAt == null ? '—' : fmt(controller.lastSyncAt!.millisecondsSinceEpoch)),
          ],
        ),
      ],
    );
  }
}

class _Section extends StatelessWidget {
  const _Section({required this.title, required this.rows});

  final String title;
  final List<MapEntry<String, String>> rows;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(title, style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 8),
            ...rows.map(
              (row) => Padding(
                padding: const EdgeInsets.symmetric(vertical: 4),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Expanded(
                      child: Text(row.key, style: Theme.of(context).textTheme.bodyMedium),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: SelectableText(
                        row.value,
                        textAlign: TextAlign.right,
                        style: Theme.of(context).textTheme.bodyMedium,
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
