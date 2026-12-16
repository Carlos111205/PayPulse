/// Runtime configuration for the PayPulse DPC.
class ApiConfig {
  ApiConfig._();

  /// Default backend base URL.
  ///
  /// `10.0.2.2` is the Android emulator's alias for the host machine's
  /// loopback interface (127.0.0.1), which is where the backend listens during
  /// development. A PHYSICAL device must instead use the host's LAN IP, e.g.
  /// `http://192.168.1.20:8080`, because `10.0.2.2` only exists on the emulator
  /// — override it via `flutter run --dart-define=BASE_URL=...` or by editing
  /// [baseUrl].
  static const String defaultBaseUrl = 'http://10.0.2.2:8080';

  /// Value reported as the DPC build version in enrollment/heartbeat payloads.
  static const String dpcVersion = '1.0.0';

  /// Build-time override for the base URL (`--dart-define=BASE_URL=...`).
  static const String _override = String.fromEnvironment('BASE_URL');

  static String? _runtimeOverride;

  /// Dynamically override the backend base URL at runtime.
  static void override(String url) {
    final trimmed = url.trim().replaceAll(RegExp(r'/+$'), '');
    _runtimeOverride = trimmed.isEmpty ? null : trimmed;
  }

  /// The effective base URL.
  static String get baseUrl =>
      _runtimeOverride ?? (_override.isEmpty ? defaultBaseUrl : _override);
}
