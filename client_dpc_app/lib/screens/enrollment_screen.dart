import 'package:flutter/material.dart';

import '../state/device_controller.dart';

/// Token entry + "Activate device" screen. On success it generates the
/// hardware key, redeems the enrollment token and prompts for device admin.
class EnrollmentScreen extends StatefulWidget {
  const EnrollmentScreen({super.key, required this.controller});

  final DeviceController controller;

  @override
  State<EnrollmentScreen> createState() => _EnrollmentScreenState();
}

class _EnrollmentScreenState extends State<EnrollmentScreen> {
  final TextEditingController _tokenController = TextEditingController();

  @override
  void dispose() {
    _tokenController.dispose();
    super.dispose();
  }

  Future<void> _activate() async {
    final token = _tokenController.text.trim();
    if (token.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Enter an enrollment token first')),
      );
      return;
    }
    final ok = await widget.controller.enroll(token);
    if (!mounted) return;
    if (!ok) {
      final message = widget.controller.lastError ?? 'Activation failed';
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(message)));
    }
  }

  @override
  Widget build(BuildContext context) {
    final controller = widget.controller;
    return Scaffold(
      appBar: AppBar(title: const Text('PayPulse activation')),
      body: Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              const Icon(Icons.phonelink_lock, size: 72),
              const SizedBox(height: 16),
              Text(
                'Activate this device',
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.headlineSmall,
              ),
              const SizedBox(height: 8),
              Text(
                'Enter the enrollment token provided by your PayPulse agent.',
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodyMedium,
              ),
              const SizedBox(height: 24),
              TextField(
                controller: _tokenController,
                autocorrect: false,
                enableSuggestions: false,
                textInputAction: TextInputAction.done,
                decoration: const InputDecoration(
                  labelText: 'Enrollment token',
                  border: OutlineInputBorder(),
                ),
                onSubmitted: (_) => controller.busy ? null : _activate(),
              ),
              const SizedBox(height: 16),
              FilledButton.icon(
                onPressed: controller.busy ? null : _activate,
                icon: controller.busy
                    ? const SizedBox(
                        width: 18,
                        height: 18,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.check_circle_outline),
                label: Text(controller.busy ? 'Activating…' : 'Activate device'),
              ),
              if (controller.lastError != null) ...<Widget>[
                const SizedBox(height: 16),
                Text(
                  controller.lastError!,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ],
              const SizedBox(height: 12),
              Text(
                'By activating, you acknowledge PAYG device financing protection. '
                'Emergency calls and payment paths remain accessible at all times.',
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodySmall,
              ),
              const SizedBox(height: 16),
              Text(
                'Backend: ${controller.baseUrl}',
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
