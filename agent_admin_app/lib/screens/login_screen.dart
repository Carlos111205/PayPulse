import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../api/api_config.dart';
import '../auth/session.dart';
import '../widgets/async_view.dart';

class LoginScreen extends StatefulWidget {
  const LoginScreen({super.key});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final _formKey = GlobalKey<FormState>();
  final _email = TextEditingController();
  final _password = TextEditingController();

  bool _isClient = false;
  bool _busy = false;
  bool _obscurePassword = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    if (kIsWeb && Uri.base.queryParameters['mode'] == 'client') {
      _isClient = true;
    }
  }

  @override
  void dispose() {
    _email.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      if (_isClient) {
        await Session.instance
            .loginCustomer(_email.text.trim(), _password.text.trim());
      } else {
        await Session.instance.login(_email.text.trim(), _password.text);
      }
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
                    form: _buildForm(context),
                    onConfigureEndpoint: _editBaseUrl,
                  ),
                ),
              ],
            );
          }
          return _FormPane(
            form: _buildForm(context, showCompactBrand: true),
            onConfigureEndpoint: _editBaseUrl,
          );
        },
      ),
    );
  }

  Widget _buildForm(BuildContext context, {bool showCompactBrand = false}) {
    final theme = Theme.of(context);
    return Form(
      key: _formKey,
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
            const SizedBox(height: 28),
          ],
          Text(
            _isClient ? 'Client Sign in' : 'Sign in to PayPulse',
            style: theme.textTheme.headlineSmall
                ?.copyWith(fontWeight: FontWeight.w600),
          ),
          const SizedBox(height: 6),
          Text(
            _isClient
                ? 'Use your National ID as username and your registered phone number as password to check your balance and pay via Pesepay.'
                : 'Enter your staff credentials to manage contracts, devices, and collections.',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 20),
          SegmentedButton<bool>(
            segments: const [
              ButtonSegment<bool>(
                value: false,
                label: Text('Staff'),
                icon: Icon(Icons.badge_outlined),
              ),
              ButtonSegment<bool>(
                value: true,
                label: Text('Client'),
                icon: Icon(Icons.person_outline),
              ),
            ],
            selected: {_isClient},
            onSelectionChanged: _busy
                ? null
                : (sel) => setState(() {
                      _isClient = sel.first;
                      _error = null;
                      _email.clear();
                      _password.clear();
                    }),
          ),
          const SizedBox(height: 20),
          TextFormField(
            controller: _email,
            keyboardType: _isClient
                ? TextInputType.text
                : TextInputType.emailAddress,
            autofillHints: _isClient
                ? const [AutofillHints.username]
                : const [AutofillHints.email],
            textInputAction: TextInputAction.next,
            decoration: InputDecoration(
              labelText: _isClient ? 'National ID' : 'Work email',
              hintText: _isClient ? '63-1234567A42' : 'name@company.co.zw',
            ),
            validator: (v) => (v == null || v.trim().isEmpty)
                ? (_isClient ? 'Enter your National ID' : 'Enter your email')
                : null,
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _password,
            obscureText: _obscurePassword,
            keyboardType: _isClient ? TextInputType.phone : TextInputType.text,
            autofillHints: _isClient
                ? const [AutofillHints.telephoneNumber]
                : const [AutofillHints.password],
            textInputAction: TextInputAction.done,
            onFieldSubmitted: (_) => _submit(),
            decoration: InputDecoration(
              labelText: _isClient ? 'Phone number' : 'Password',
              hintText: _isClient ? '+263771234567 or 0771234567' : null,
              suffixIcon: IconButton(
                tooltip: _obscurePassword ? 'Show' : 'Hide',
                onPressed: () =>
                    setState(() => _obscurePassword = !_obscurePassword),
                icon: Icon(_obscurePassword
                    ? Icons.visibility_outlined
                    : Icons.visibility_off_outlined),
              ),
            ),
            validator: (v) => (v == null || v.isEmpty)
                ? (_isClient
                    ? 'Enter your phone number'
                    : 'Enter your password')
                : null,
          ),
          if (_error != null) ...[
            const SizedBox(height: 16),
            Container(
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
                      _error!,
                      style: theme.textTheme.bodySmall?.copyWith(
                        color: theme.colorScheme.onErrorContainer,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
          const SizedBox(height: 24),
          SizedBox(
            height: 46,
            child: FilledButton(
              onPressed: _busy ? null : _submit,
              child: _busy
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('Sign in'),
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
