import 'package:flutter/material.dart';

import '../api/api_config.dart';
import '../api/api_exception.dart';
import '../auth/session.dart';
import '../util/format.dart';
import '../util/url_opener.dart';
import '../widgets/async_view.dart';

/// Unified PayPulse login screen.
///
/// * Default public view renders ONLY the client phone-number login with the
///   PayPulse logo and a single **"Make Payment"** CTA button — zero visible
///   staff/admin links, toggles, or hints.
/// * Tapping/clicking the PayPulse logo 4 times within 3 seconds reveals the
///   hidden Staff / Admin credential sign-in form.
class LoginScreen extends StatefulWidget {
  const LoginScreen({super.key});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final _clientFormKey = GlobalKey<FormState>();
  final _staffFormKey = GlobalKey<FormState>();

  final _phoneController = TextEditingController();
  final _email = TextEditingController();
  final _password = TextEditingController();

  bool _showStaffLogin = false;
  bool _busy = false;
  bool _obscurePassword = true;
  String? _error;

  DateTime? _firstLogoTapAt;
  int _logoTapCount = 0;

  @override
  void dispose() {
    _phoneController.dispose();
    _email.dispose();
    _password.dispose();
    super.dispose();
  }

  void _handleLogoTap() {
    final now = DateTime.now();
    if (_firstLogoTapAt == null ||
        now.difference(_firstLogoTapAt!) > const Duration(seconds: 3)) {
      _firstLogoTapAt = now;
      _logoTapCount = 1;
      return;
    }
    _logoTapCount++;
    if (_logoTapCount >= 4) {
      setState(() {
        _showStaffLogin = true;
        _error = null;
        _logoTapCount = 0;
        _firstLogoTapAt = null;
        _email.clear();
        _password.clear();
      });
    }
  }

  Future<void> _submitClient() async {
    if (!_clientFormKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await Session.instance.loginClientPhone(_phoneController.text.trim());
    } on ApiException catch (e) {
      if (mounted) {
        final msg = (e.status == 401 || e.status == 403 || e.status == 404)
            ? 'No active plan found for this number. Please check the number or contact support.'
            : e.message;
        setState(() => _error = msg);
      }
    } catch (e) {
      if (mounted) {
        setState(() => _error = describeError(e));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _submitStaff() async {
    if (!_staffFormKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await Session.instance.login(_email.text.trim(), _password.text);
    } catch (e) {
      if (mounted) {
        setState(() => _error = describeError(e));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _editBaseUrl() async {
    final controller = TextEditingController(text: ApiConfig.baseUrl);
    final result = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('API endpoint'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            TextField(
              controller: controller,
              autofocus: true,
              decoration: const InputDecoration(
                labelText: 'Backend URL',
                hintText: 'http://localhost:8080',
              ),
            ),
            const SizedBox(height: 12),
            Text(
              'Default: ${ApiConfig.defaultBaseUrl}',
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, ''),
            child: const Text('Reset'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, controller.text),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    if (result == null) return;
    await ApiConfig.setBaseUrl(result);
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    if (!_showStaffLogin) {
      return _buildClientView(context);
    }
    return Scaffold(
      body: LayoutBuilder(
        builder: (context, constraints) {
          final wide = constraints.maxWidth >= 860;
          if (wide) {
            return Row(
              children: [
                const Expanded(flex: 5, child: _BrandPanel()),
                Expanded(
                  flex: 6,
                  child: _FormPane(
                    form: _buildStaffForm(context),
                    onConfigureEndpoint: _editBaseUrl,
                  ),
                ),
              ],
            );
          }
          return _FormPane(
            form: _buildStaffForm(context, showCompactBrand: true),
            onConfigureEndpoint: _editBaseUrl,
          );
        },
      ),
    );
  }

  Widget _buildClientView(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 32),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: Form(
                key: _clientFormKey,
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Center(
                      child: GestureDetector(
                        key: const Key('paypulse_logo_trigger'),
                        behavior: HitTestBehavior.opaque,
                        onTap: _handleLogoTap,
                        child: Column(
                          children: [
                            const _PayPulseMark(size: 64),
                            const SizedBox(height: 14),
                            Text(
                              'PayPulse',
                              style: theme.textTheme.headlineSmall?.copyWith(
                                fontWeight: FontWeight.w800,
                                letterSpacing: -0.3,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      'Enter your registered mobile number to view your device balance and make a payment.',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(height: 28),
                    TextFormField(
                      key: const Key('client_phone_field'),
                      controller: _phoneController,
                      keyboardType: TextInputType.phone,
                      autofillHints: const [AutofillHints.telephoneNumber],
                      textInputAction: TextInputAction.done,
                      onFieldSubmitted: (_) => _busy ? null : _submitClient(),
                      decoration: const InputDecoration(
                        labelText: 'Mobile Number',
                        hintText: '077 123 4567 or +263 77 123 4567',
                        prefixIcon: Icon(Icons.phone_outlined),
                      ),
                      validator: (v) {
                        if (normalizeZimbabwePhone(v ?? '') == null) {
                          return 'Enter a valid Zimbabwean mobile number (e.g. 077... or +263 77...)';
                        }
                        return null;
                      },
                    ),
                    if (_error != null) ...[
                      const SizedBox(height: 16),
                      _ErrorBox(message: _error!),
                    ],
                    const SizedBox(height: 20),
                    SizedBox(
                      height: 50,
                      child: FilledButton.icon(
                        key: const Key('client_make_payment_btn'),
                        onPressed: _busy ? null : _submitClient,
                        icon: _busy
                            ? const SizedBox(
                                width: 18,
                                height: 18,
                                child: CircularProgressIndicator(strokeWidth: 2),
                              )
                            : const Icon(Icons.payments_outlined),
                        label: Text(
                          _busy ? 'Checking Plan…' : 'Make Payment',
                          style: const TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(height: 16),
                    Center(
                      child: TextButton.icon(
                        key: const Key('client_emergency_number_btn'),
                        onPressed: () => openExternalUrl('tel:+263774664666'),
                        icon: const Icon(Icons.emergency_outlined, size: 18),
                        label: const Text(
                          'Emergency & Support: +263774664666',
                          style: TextStyle(fontWeight: FontWeight.w600),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildStaffForm(BuildContext context, {bool showCompactBrand = false}) {
    final theme = Theme.of(context);
    return Form(
      key: _staffFormKey,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (showCompactBrand) ...[
            Row(
              children: [
                const _PayPulseMark(size: 32),
                const SizedBox(width: 10),
                Text(
                  'PayPulse',
                  style: theme.textTheme.titleLarge
                      ?.copyWith(fontWeight: FontWeight.w700),
                ),
              ],
            ),
            const SizedBox(height: 24),
          ],
          Text(
            'Sign in to PayPulse',
            style: theme.textTheme.headlineSmall
                ?.copyWith(fontWeight: FontWeight.w600),
          ),
          const SizedBox(height: 6),
          Text(
            'Enter your staff credentials to manage contracts, devices, and collections.',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 24),
          TextFormField(
            controller: _email,
            keyboardType: TextInputType.emailAddress,
            autofillHints: const [AutofillHints.email],
            textInputAction: TextInputAction.next,
            decoration: const InputDecoration(
              labelText: 'Work email',
              hintText: 'name@company.co.zw',
            ),
            validator: (v) =>
                (v == null || v.trim().isEmpty) ? 'Enter your email' : null,
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _password,
            obscureText: _obscurePassword,
            autofillHints: const [AutofillHints.password],
            textInputAction: TextInputAction.done,
            onFieldSubmitted: (_) => _submitStaff(),
            decoration: InputDecoration(
              labelText: 'Password',
              suffixIcon: IconButton(
                tooltip: _obscurePassword ? 'Show' : 'Hide',
                onPressed: () =>
                    setState(() => _obscurePassword = !_obscurePassword),
                icon: Icon(_obscurePassword
                    ? Icons.visibility_outlined
                    : Icons.visibility_off_outlined),
              ),
            ),
            validator: (v) =>
                (v == null || v.isEmpty) ? 'Enter your password' : null,
          ),
          if (_error != null) ...[
            const SizedBox(height: 16),
            _ErrorBox(message: _error!),
          ],
          const SizedBox(height: 24),
          SizedBox(
            height: 46,
            child: FilledButton(
              onPressed: _busy ? null : _submitStaff,
              child: _busy
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('Sign in'),
            ),
          ),
          const SizedBox(height: 12),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              onPressed: _busy
                  ? null
                  : () => setState(() {
                        _showStaffLogin = false;
                        _error = null;
                      }),
              icon: const Icon(Icons.arrow_back, size: 18),
              label: const Text('Back to client payment'),
            ),
          ),
        ],
      ),
    );
  }
}

class _ErrorBox extends StatelessWidget {
  const _ErrorBox({required this.message});

  final String message;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: theme.colorScheme.errorContainer,
        borderRadius: BorderRadius.circular(10),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.error_outline,
              size: 18, color: theme.colorScheme.onErrorContainer),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              message,
              style: theme.textTheme.bodySmall?.copyWith(
                color: theme.colorScheme.onErrorContainer,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _FormPane extends StatelessWidget {
  const _FormPane({
    required this.form,
    required this.onConfigureEndpoint,
  });

  final Widget form;
  final VoidCallback onConfigureEndpoint;

  @override
  Widget build(BuildContext context) {
    return Stack(
      children: [
        Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.symmetric(horizontal: 28, vertical: 40),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 400),
              child: form,
            ),
          ),
        ),
        Positioned(
          top: 16,
          right: 16,
          child: IconButton(
            tooltip: 'API endpoint (${ApiConfig.baseUrl})',
            onPressed: onConfigureEndpoint,
            icon: const Icon(Icons.tune),
          ),
        ),
      ],
    );
  }
}

class _BrandPanel extends StatelessWidget {
  const _BrandPanel();

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Color(0xFF0B192C),
        border: Border(
          right: BorderSide(color: Color(0xFF1E324D)),
        ),
      ),
      padding: const EdgeInsets.all(48),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Row(
            children: const [
              _PayPulseMark(size: 36),
              SizedBox(width: 12),
              Text(
                'PayPulse',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 22,
                  fontWeight: FontWeight.w700,
                  letterSpacing: -0.3,
                ),
              ),
            ],
          ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: const [
              Text(
                'Device Financing &\nPortfolio Operations',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 30,
                  fontWeight: FontWeight.w600,
                  height: 1.2,
                  letterSpacing: -0.5,
                ),
              ),
              SizedBox(height: 18),
              Text(
                'Manage customer contracts, device provisioning, EcoCash & InnBucks settlements, and fleet policy enforcement from one workspace.',
                style: TextStyle(
                  color: Color(0xFFA8BACF),
                  fontSize: 15,
                  height: 1.5,
                ),
              ),
              SizedBox(height: 32),
              _FeatureLine(label: 'USD and ZWG double-entry contract ledgers'),
              SizedBox(height: 12),
              _FeatureLine(label: 'Asymmetric signed device leases & lock control'),
              SizedBox(height: 12),
              _FeatureLine(label: 'Paynow verified webhook & poll reconciliation'),
            ],
          ),
          const Text(
            'PayPulse Zimbabwe',
            style: TextStyle(
              color: Color(0xFF6B829E),
              fontSize: 13,
            ),
          ),
        ],
      ),
    );
  }
}

class _FeatureLine extends StatelessWidget {
  const _FeatureLine({required this.label});

  final String label;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Container(
          width: 6,
          height: 6,
          decoration: const BoxDecoration(
            color: Color(0xFF38BDF8),
            shape: BoxShape.circle,
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Text(
            label,
            style: const TextStyle(
              color: Color(0xFFD5E1EE),
              fontSize: 14,
            ),
          ),
        ),
      ],
    );
  }
}

class _PayPulseMark extends StatelessWidget {
  const _PayPulseMark({required this.size});

  final double size;

  @override
  Widget build(BuildContext context) {
    return CustomPaint(
      size: Size.square(size),
      painter: _PayPulseMarkPainter(),
    );
  }
}

class _PayPulseMarkPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final bg = Paint()..color = const Color(0xFF155EEF);
    final rect = RRect.fromRectAndRadius(
      Offset.zero & size,
      Radius.circular(size.width * 0.24),
    );
    canvas.drawRRect(rect, bg);

    final stroke = Paint()
      ..color = Colors.white
      ..style = PaintingStyle.stroke
      ..strokeWidth = size.width * 0.11
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;

    final w = size.width;
    final h = size.height;
    final path = Path()
      ..moveTo(w * 0.22, h * 0.54)
      ..lineTo(w * 0.38, h * 0.54)
      ..lineTo(w * 0.48, h * 0.28)
      ..lineTo(w * 0.58, h * 0.72)
      ..lineTo(w * 0.68, h * 0.48)
      ..lineTo(w * 0.78, h * 0.48);
    canvas.drawPath(path, stroke);
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}
