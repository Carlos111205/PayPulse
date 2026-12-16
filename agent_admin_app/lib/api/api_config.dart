import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Central API configuration.
///
/// The base URL can be overridden at runtime (and is persisted), otherwise a
/// sensible platform default is used:
///   * Android emulator -> http://10.0.2.2:8080
///   * everything else  -> http://localhost:8080
class ApiConfig {
  ApiConfig._();

  /// REST prefix for all staff endpoints.
  static const String apiPrefix = '/api/v1';

  static const String _kBaseUrl = 'pp_base_url';

  static String? _override;

  static const String _envBaseUrl = String.fromEnvironment('API_BASE_URL');

  static String get _webOrigin => Uri.base.origin;

  /// Default base URL based on the platform we are running on.
  static String get defaultBaseUrl {
    if (_envBaseUrl.isNotEmpty) return _envBaseUrl;
    if (kIsWeb) {
      final origin = _webOrigin;
      if (origin.startsWith('http') &&
          !origin.contains('vercel.app') &&
          !origin.startsWith('http://localhost:') &&
          !origin.startsWith('http://127.0.0.1:')) {
        return origin;
      }
      return 'http://localhost:8080';
    }
    if (defaultTargetPlatform == TargetPlatform.android) {
      return 'http://10.0.2.2:8080';
    }
    return 'http://localhost:8080';
  }

  /// Effective base URL (override if set, otherwise the default).
  static String get baseUrl {
    final o = _override;
    if (o != null && o.isNotEmpty) return o;
    return defaultBaseUrl;
  }

  /// Whether an explicit override is active.
  static bool get isOverridden => _override != null && _override!.isNotEmpty;

  /// Load any persisted override. Call once during app start-up.
  static Future<void> init() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      _override = prefs.getString(_kBaseUrl);
    } catch (_) {
      // Storage unavailable - fall back to the platform default.
    }
  }

  /// Persist (or clear) a base URL override. Passing null/empty clears it.
  static Future<void> setBaseUrl(String? url) async {
    final trimmed = (url == null || url.trim().isEmpty) ? null : url.trim();
    _override = trimmed;
    try {
      final prefs = await SharedPreferences.getInstance();
      if (trimmed == null) {
        await prefs.remove(_kBaseUrl);
      } else {
        await prefs.setString(_kBaseUrl, trimmed);
      }
    } catch (_) {
      // Ignore persistence failures - the in-memory override still applies.
    }
  }
}
