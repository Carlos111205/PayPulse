import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../api/api_client.dart';
import '../api/api_exception.dart';
import '../util/format.dart';

/// Holds authentication state (tokens + profile) and persists it via
/// [SharedPreferences]. Notifies listeners on any change so the widget tree can
/// react (e.g. switch between the login screen and the shell).
class Session extends ChangeNotifier {
  Session._();

  static final Session instance = Session._();

  /// The API client bound at start-up. See `main.dart`.
  late ApiClient api;

  static const _kAccess = 'accessToken';
  static const _kRefresh = 'refreshToken';
  static const _kRole = 'role';
  static const _kName = 'fullName';
  static const _kEmail = 'email';

  SharedPreferences? _prefs;

  String? accessToken;
  String? refreshToken;
  String? role;
  String? fullName;
  String? email;

  bool get isAuthenticated => accessToken != null && accessToken!.isNotEmpty;
  bool get isCustomer => role == 'CUSTOMER';
  bool get isAdmin => role == 'ADMIN';
  bool get canViewReports => role == 'ADMIN' || role == 'FINANCE_OFFICER';

  String get displayName => (fullName != null && fullName!.isNotEmpty)
      ? fullName!
      : (email ?? 'Signed in');

  String get roleLabel => (role ?? 'UNKNOWN').replaceAll('_', ' ');

  /// Load persisted state. Call once during app start-up.
  Future<void> init() async {
    try {
      _prefs = await SharedPreferences.getInstance();
      accessToken = _prefs!.getString(_kAccess);
      refreshToken = _prefs!.getString(_kRefresh);
      role = _prefs!.getString(_kRole);
      fullName = _prefs!.getString(_kName);
      email = _prefs!.getString(_kEmail);
    } catch (_) {
      // Storage unavailable.
    }
    notifyListeners();
  }

  Future<void> login(String email, String password) async {
    final res = await api.login(email, password);
    final access = J.strOrNull(res['accessToken']);
    if (access == null) {
      throw ApiException('Login response did not contain an access token.');
    }
    accessToken = access;
    refreshToken = J.strOrNull(res['refreshToken']);
    this.email = email;
    try {
      final me = await api.me();
      role = J.strOrNull(me['role']);
      fullName = J.strOrNull(me['fullName']);
      this.email = J.strOrNull(me['email']) ?? email;
    } catch (_) {
      // Profile fetch failed - not fatal, tokens are still valid.
    }
    await _persist();
    notifyListeners();
  }

  Future<void> loginCustomer(String nationalId, String phoneNumber) async {
    final res = await api.customerLogin(nationalId, phoneNumber);
    final access = J.strOrNull(res['accessToken']);
    if (access == null) {
      throw ApiException('Login response did not contain an access token.');
    }
    accessToken = access;
    refreshToken = null;
    role = J.strOrNull(res['role']) ?? 'CUSTOMER';
    fullName = J.strOrNull(res['fullName']);
    email = J.strOrNull(res['phoneNumber']) ?? phoneNumber;
    await _persist();
    notifyListeners();
  }

  /// Refresh the access token using the stored refresh token.
  Future<void> refresh() async {
    final rt = refreshToken;
    if (rt == null || rt.isEmpty) {
      throw ApiException('No refresh token available.', status: 401);
    }
    final res = await api.refresh(rt);
    final access = J.strOrNull(res['accessToken']);
    if (access == null) {
      throw ApiException('Refresh response did not contain an access token.');
    }
    accessToken = access;
    refreshToken = J.strOrNull(res['refreshToken']) ?? rt;
    await _persist();
    notifyListeners();
  }

  Future<void> logout() async {
    final rt = refreshToken;
    if (rt != null && rt.isNotEmpty) {
      try {
        await api.logout(rt);
      } catch (_) {
        // Best-effort server-side logout.
      }
    }
    await clear();
  }

  /// Clear all local auth state.
  Future<void> clear() async {
    accessToken = null;
    refreshToken = null;
    role = null;
    fullName = null;
    email = null;
    try {
      await _prefs?.remove(_kAccess);
      await _prefs?.remove(_kRefresh);
      await _prefs?.remove(_kRole);
      await _prefs?.remove(_kName);
      await _prefs?.remove(_kEmail);
    } catch (_) {
      // Ignore.
    }
    notifyListeners();
  }

  Future<void> _persist() async {
    final prefs = _prefs;
    if (prefs == null) return;
    try {
      if (accessToken != null) await prefs.setString(_kAccess, accessToken!);
      if (refreshToken != null) await prefs.setString(_kRefresh, refreshToken!);
      if (role != null) await prefs.setString(_kRole, role!);
      if (fullName != null) await prefs.setString(_kName, fullName!);
      if (email != null) await prefs.setString(_kEmail, email!);
    } catch (_) {
      // Ignore.
    }
  }
}
