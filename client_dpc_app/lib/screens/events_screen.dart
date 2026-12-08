import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../state/device_controller.dart';

/// Lists locally recorded events and lets the customer report a new one.
class EventsScreen extends StatelessWidget {
  const EventsScreen({super.key, required this.controller});

  final DeviceController controller;

  Future<void> _report(BuildContext context) async {
    final type = await showModalBottomSheet<String>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          children: DeviceEventType.all
              .map(
                (type) => ListTile(
                  title: Text(type),
                  onTap: () => Navigator.pop(sheetContext, type),
                ),
              )
              .toList(),
        ),
      ),
    );
    if (type == null) return;
    await controller.recordEvent(type, <String, dynamic>{'source': 'manual'});
  }

  @override
  Widget build(BuildContext context) {
    final dateFormat = DateFormat.yMMMd().add_jm();
    return Scaffold(
      body: controller.events.isEmpty
          ? const Center(child: Text('No events recorded yet'))
          : ListView.separated(
              itemCount: controller.events.length,
              separatorBuilder: (_, _) => const Divider(height: 1),
              itemBuilder: (context, index) {
                final event = controller.events[index];
                return ListTile(
                  leading: Icon(event.reported ? Icons.cloud_done : Icons.cloud_off),
                  title: Text(event.type),
                  subtitle: Text(dateFormat.format(event.timestamp.toLocal())),
                  trailing: event.reported
                      ? const Text('reported')
                      : const Text('local'),
                );
              },
            ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: () => _report(context),
        icon: const Icon(Icons.report),
        label: const Text('Report event'),
      ),
    );
  }
}
