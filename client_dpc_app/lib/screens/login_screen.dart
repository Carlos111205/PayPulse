import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../api/api_config.dart';
import '../state/client_state.dart';

/// Single-input frictionless phone-only login screen bound to the enrolled
/// smartphone's hardware identifier.
class LoginScreen extends ConsumerStatefulWidget {
  const LoginScreen({
    super.key,
    this.onOpenTokenEnrollment,
  });

  final VoidCallback? onOpenTokenEnrollment;

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _phoneController = TextEditingController();
  final _deviceOverrideController = TextEditingController();
  final _urlController = TextEditingController(text: ApiConfig.baseUrl);
  bool _showAdvanced = false;

  @override
  void dispose() {
    _phoneController.dispose();
    _deviceOverrideController.dispose();
    _urlController.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final notifier = ref.read(clientStateProvider.notifier);
    if (_showAdvanced && _urlController.text.trim().isNotEmpty) {
      await notifier.setServerUrl(_urlController.text.trim());
    }
    await notifier.loginWithPhone(
      _phoneController.text,
      deviceIdOverride: _showAdvanced ? _deviceOverrideController.text : null,
    );
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(clientStateProvider);
    final theme = Theme.of(context);

    return Scaffold(
      backgroundColor: const Color(0xFFF8FAFC),
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 440),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Container(
                    width: 72,
                    height: 72,
                    alignment: Alignment.center,
                    decoration: BoxDecoration(
                      color: const Color(0xFF0B57D0),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: const Icon(
                      Icons.smartphone_rounded,
                      color: Colors.white,
                      size: 38,
                    ),
                  ),
                  const SizedBox(height: 20),
                  Text(
                    'Welcome to PayPulse',
                    style: theme.textTheme.headlineMedium?.copyWith(
                      fontWeight: FontWeight.w800,
                      color: const Color(0xFF0F172A),
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    'Enter your Zimbabwean mobile number to view your phone financing plan and make payments.',
                    style: theme.textTheme.bodyLarge?.copyWith(
                      color: const Color(0xFF475569),
                    ),
                  ),
                  const SizedBox(height: 28),
                  Card(
                    elevation: 0,
                    color: Colors.white,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(18),
                      side: const BorderSide(color: Color(0xFFE2E8F0)),
                    ),
                    child: Padding(
                      padding: const EdgeInsets.all(20),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          TextField(
                            key: const Key('client_phone_field'),
                            controller: _phoneController,
                            keyboardType: TextInputType.phone,
                            textInputAction: TextInputAction.done,
                            autofillHints: const [AutofillHints.telephoneNumber],
                            style: const TextStyle(
                              fontSize: 20,
                              fontWeight: FontWeight.w700,
                              letterSpacing: 0.5,
                            ),
                            decoration: InputDecoration(
                              labelText: 'Mobile Number',
                              hintText: '+263 77 123 4567 or 077 123 4567',
                              prefixIcon: const Icon(Icons.phone_rounded),
                              border: OutlineInputBorder(
                                borderRadius: BorderRadius.circular(12),
                              ),
                            ),
                            onSubmitted: (_) => state.busy ? null : _submit(),
                          ),
                          const SizedBox(height: 12),
                          Row(
                            children: [
                              const Icon(
                                Icons.verified_user_outlined,
                                size: 16,
                                color: Color(0xFF0B57D0),
                              ),
                              const SizedBox(width: 6),
                              Expanded(
                                child: Text(
                                  state.deviceId == null
                                      ? 'Bound to this phone hardware ID'
                                      : 'Device ID: ${state.deviceId}',
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(
                                    fontSize: 12,
                                    color: Color(0xFF64748B),
                                  ),
                                ),
                              ),
                            ],
                          ),
                          if (state.error != null) ...[
                            const SizedBox(height: 14),
                            Container(
                              padding: const EdgeInsets.all(12),
                              decoration: BoxDecoration(
                                color: const Color(0xFFFEE2E2),
                                borderRadius: BorderRadius.circular(10),
                              ),
                              child: Row(
                                children: [
                                  const Icon(
                                    Icons.error_outline,
                                    color: Color(0xFF991B1B),
                                    size: 20,
                                  ),
                                  const SizedBox(width: 8),
                                  Expanded(
                                    child: Text(
                                      state.error!,
                                      style: const TextStyle(
                                        color: Color(0xFF991B1B),
                                        fontWeight: FontWeight.w600,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                          const SizedBox(height: 18),
                          SizedBox(
                            height: 54,
                            child: FilledButton.icon(
                              key: const Key('client_login_button'),
                              onPressed: state.busy ? null : _submit,
                              icon: state.busy
                                  ? const SizedBox(
                                      width: 20,
                                      height: 20,
                                      child: CircularProgressIndicator(
                                        strokeWidth: 2.5,
                                        color: Colors.white,
                                      ),
                                    )
                                  : const Icon(Icons.arrow_forward_rounded),
                              label: Text(
                                state.busy ? 'Checking Contract...' : 'Continue',
                                style: const TextStyle(
                                  fontSize: 17,
                                  fontWeight: FontWeight.w800,
                                ),
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      TextButton.icon(
                        onPressed: () =>
                            setState(() => _showAdvanced = !_showAdvanced),
                        icon: const Icon(Icons.tune_rounded, size: 18),
                        label: Text(
                            _showAdvanced ? 'Hide device setup' : 'Device setup'),
                      ),
                      if (widget.onOpenTokenEnrollment != null)
                        TextButton.icon(
                          onPressed: widget.onOpenTokenEnrollment,
                          icon: const Icon(Icons.qr_code_2_rounded, size: 18),
                          label: const Text('Agent activation'),
                        ),
                    ],
                  ),
                  if (_showAdvanced) ...[
                    const SizedBox(height: 8),
                    TextField(
                      controller: _urlController,
                      decoration: const InputDecoration(
                        labelText: 'Server URL',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                    ),
                    const SizedBox(height: 10),
                    TextField(
                      controller: _deviceOverrideController,
                      decoration: const InputDecoration(
                        labelText: 'Override Device ID / Serial (optional)',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
