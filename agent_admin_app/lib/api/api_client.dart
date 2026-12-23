import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;

import '../auth/session.dart';
import 'api_config.dart';
import 'api_exception.dart';

/// Thin HTTP client for the PayPulse staff backend.
///
/// * Adds `Authorization: Bearer <accessToken>` to authenticated calls.
/// * On `401` attempts a single token refresh (via [Session.refresh]) and
///   retries the request once; if that fails the session is cleared.
/// * Parses RFC7807 `application/problem+json` bodies into [ApiException].
class ApiClient {
  ApiClient(this._session);

  final Session _session;
  final http.Client _http = http.Client();

  Uri _uri(String path, [Map<String, dynamic>? query]) {
    final base = Uri.parse(ApiConfig.baseUrl + ApiConfig.apiPrefix + path);
    if (query == null || query.isEmpty) return base;
    final cleaned = <String, String>{};
    query.forEach((k, v) {
      if (v == null) return;
      final s = v.toString();
      if (s.isEmpty) return;
      cleaned[k] = s;
    });
    if (cleaned.isEmpty) return base;
    return base.replace(queryParameters: cleaned);
  }

  Map<String, String> _headers({required bool auth}) {
    final headers = <String, String>{
      'Accept': 'application/json, text/plain, */*',
      'Content-Type': 'application/json',
    };
    if (auth) {
      final token = _session.accessToken;
      if (token != null && token.isNotEmpty) {
        headers['Authorization'] = 'Bearer $token';
      }
    }
    return headers;
  }

  static const Duration _requestTimeout = Duration(seconds: 15);
  static const Duration _uploadTimeout = Duration(seconds: 60);

  Future<http.Response> _raw(
    String method,
    Uri uri,
    Map<String, String> headers,
    Object? body, {
    Duration? timeout,
  }) {
    final encoded = body == null ? null : jsonEncode(body);
    Future<http.Response> call;
    switch (method) {
      case 'GET':
        call = _http.get(uri, headers: headers);
        break;
      case 'POST':
        call = _http.post(uri, headers: headers, body: encoded);
        break;
      case 'PUT':
        call = _http.put(uri, headers: headers, body: encoded);
        break;
      case 'DELETE':
        call = _http.delete(uri, headers: headers, body: encoded);
        break;
      default:
        throw UnsupportedError('Unsupported method $method');
    }
    return call.timeout(timeout ?? _requestTimeout);
  }

  Future<dynamic> _send(
    String method,
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool auth = true,
    bool retry = true,
    Duration? timeout,
  }) async {
    final uri = _uri(path, query);
    http.Response resp;
    try {
      resp = await _raw(method, uri, _headers(auth: auth), body, timeout: timeout);
    } on TimeoutException {
      throw ApiException(
          'Request timed out connecting to ${ApiConfig.baseUrl}. Check that the backend is running.');
    } catch (e) {
      throw ApiException('Could not reach ${ApiConfig.baseUrl}. ($e)');
    }

    if (resp.statusCode == 401 && auth && retry) {
      final refreshed = await _tryRefresh();
      if (refreshed) {
        return _send(method, path,
            query: query, body: body, auth: auth, retry: false, timeout: timeout);
      }
      await _session.clear();
      throw _problem(resp);
    }

    if (resp.statusCode >= 200 && resp.statusCode < 300) {
      if (resp.statusCode == 204 || resp.body.isEmpty) return null;
      final contentType = resp.headers['content-type'] ?? '';
      if (contentType.contains('json')) {
        try {
          return jsonDecode(resp.body);
        } catch (_) {
          return resp.body;
        }
      }
      return resp.body;
    }

    throw _problem(resp);
  }

  Future<bool> _tryRefresh() async {
    final rt = _session.refreshToken;
    if (rt == null || rt.isEmpty) return false;
    try {
      await _session.refresh();
      return true;
    } catch (_) {
      return false;
    }
  }

  ApiException _problem(http.Response resp) {
    try {
      final decoded = jsonDecode(resp.body);
      if (decoded is Map) {
        final detail = decoded['detail'];
        final title = decoded['title'];
        final code = decoded['code'];
        final fieldErrors = decoded['fieldErrors'];
        var message = (detail ?? title ?? 'Request failed')
            .toString()
            .trim();
        if (message.isEmpty) message = 'Request failed';
        if (fieldErrors is Map && fieldErrors.isNotEmpty) {
          final fields = fieldErrors.entries
              .map((e) => '${e.key}: ${e.value}')
              .join(', ');
          message = '$message — $fields';
        }
        return ApiException(message,
            code: code?.toString(), status: resp.statusCode);
      }
    } catch (_) {
      // Not a problem+json body.
    }
    return ApiException('Request failed (HTTP ${resp.statusCode})',
        status: resp.statusCode);
  }

  // ---------------------------------------------------------------------------
  // Auth
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> login(String email, String password) async {
    final res = await _send('POST', '/auth/login',
        body: {'email': email, 'password': password}, auth: false);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> customerLogin(
      String nationalId, String phoneNumber) async {
    final res = await _send('POST', '/customer/auth/login',
        body: {'nationalId': nationalId, 'phoneNumber': phoneNumber},
        auth: false);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> customerPortfolio() async {
    final res = await _send('GET', '/customer/me');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> customerInitiatePayment(
      Map<String, dynamic> body) async {
    final res =
        await _send('POST', '/customer/payments/initiate', body: body);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> customerPaymentStatus(String paymentId) async {
    final res = await _send('GET', '/customer/payments/$paymentId/status');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> clientAuth(
      String phoneNumber, String deviceId) async {
    final res = await _send('POST', '/client/auth',
        body: {'phoneNumber': phoneNumber, 'deviceId': deviceId}, auth: false);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> clientContractByPhone(String phoneE164) async {
    final res = await _send(
        'GET', '/client/contract/${Uri.encodeComponent(phoneE164)}');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> clientInitiatePayment(
      Map<String, dynamic> body) async {
    final res = await _send('POST', '/client/payments/initiate', body: body);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> clientPaymentStatus(String paymentId) async {
    final res = await _send('GET', '/client/payments/$paymentId/status');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> refresh(String refreshToken) async {
    final res = await _send('POST', '/auth/refresh',
        body: {'refreshToken': refreshToken}, auth: false);
    return _asMap(res);
  }

  Future<void> logout(String refreshToken) async {
    await _send('POST', '/auth/logout',
        body: {'refreshToken': refreshToken}, auth: false);
  }

  Future<Map<String, dynamic>> me() async {
    final res = await _send('GET', '/auth/me');
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Contracts
  // ---------------------------------------------------------------------------

  Future<List<Map<String, dynamic>>> activePlans() async {
    final res = await _send('GET', '/agent/contracts/plans');
    return _asList(res);
  }

  Future<Map<String, dynamic>> createContract(Map<String, dynamic> body) async {
    final res = await _send('POST', '/agent/contracts', body: body);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> getContract(String reference) async {
    final res = await _send(
        'GET', '/agent/contracts/${Uri.encodeComponent(reference)}');
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Payments
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> initiatePayment(Map<String, dynamic> body) async {
    final res = await _send('POST', '/agent/payments/initiate', body: body);
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Enrollment
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> mintEnrollmentToken(String contractId) async {
    final res = await _send('POST', '/enrollment/tokens',
        body: {'contractId': contractId});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> provisioningQr(String contractId) async {
    final res = await _send(
        'GET', '/enrollment/provisioning-qr/${Uri.encodeComponent(contractId)}');
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Fleet (admin)
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> fleet({
    String? status,
    String? agentId,
    String? currency,
    String? planId,
    bool? offlineOnly,
    String? q,
    int page = 0,
    int size = 20,
    String? sortBy,
    String? direction,
  }) async {
    final res = await _send('GET', '/admin/fleet', query: {
      'status': status,
      'agentId': agentId,
      'currency': currency,
      'planId': planId,
      'offlineOnly': offlineOnly,
      'q': q,
      'page': page,
      'size': size,
      'sortBy': sortBy,
      'direction': direction,
    });
    return _asMap(res);
  }

  Future<Map<String, dynamic>> fleetDetail(String contractId) async {
    final res = await _send(
        'GET', '/admin/fleet/${Uri.encodeComponent(contractId)}');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> deviceLock(String contractId, String reason) async {
    final res = await _send('POST',
        '/admin/devices/${Uri.encodeComponent(contractId)}/lock',
        body: {'reason': reason});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> deviceTemporaryUnlock(
      String contractId, String reason, String until) async {
    final res = await _send('POST',
        '/admin/devices/${Uri.encodeComponent(contractId)}/temporary-unlock',
        body: {'reason': reason, 'until': until});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> deviceGrace(
      String contractId, String reason, int hours) async {
    final res = await _send('POST',
        '/admin/devices/${Uri.encodeComponent(contractId)}/grace',
        body: {'reason': reason, 'hours': hours});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> deviceRelease(
      String contractId, String reason, String? secondApproverEmail) async {
    final res = await _send('POST',
        '/admin/devices/${Uri.encodeComponent(contractId)}/release',
        body: {
          'reason': reason,
          if (secondApproverEmail != null && secondApproverEmail.isNotEmpty)
            'secondApproverEmail': secondApproverEmail,
        });
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Users (admin)
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> users({int page = 0, int size = 20}) async {
    final res = await _send('GET', '/admin/users',
        query: {'page': page, 'size': size});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> createUser(Map<String, dynamic> body) async {
    final res = await _send('POST', '/admin/users', body: body);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> changeUserRole(
      String userId, String role, String? reason) async {
    final res = await _send('PUT',
        '/admin/users/${Uri.encodeComponent(userId)}/role',
        body: {'role': role, if (reason != null && reason.isNotEmpty) 'reason': reason});
    return _asMap(res);
  }

  Future<Map<String, dynamic>> setUserActive(
      String userId, bool active, String? reason) async {
    final res = await _send('PUT',
        '/admin/users/${Uri.encodeComponent(userId)}/active',
        body: {'active': active, if (reason != null && reason.isNotEmpty) 'reason': reason});
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Plans (admin)
  // ---------------------------------------------------------------------------

  Future<List<Map<String, dynamic>>> plans() async {
    final res = await _send('GET', '/admin/plans');
    return _asList(res);
  }

  Future<Map<String, dynamic>> createPlan(Map<String, dynamic> body) async {
    final res = await _send('POST', '/admin/plans', body: body);
    return _asMap(res);
  }

  Future<Map<String, dynamic>> setPlanActive(String planId, bool active) async {
    final res = await _send('PUT',
        '/admin/plans/${Uri.encodeComponent(planId)}/active',
        body: {'active': active});
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Exchange rates (admin)
  // ---------------------------------------------------------------------------

  Future<List<Map<String, dynamic>>> exchangeRates() async {
    final res = await _send('GET', '/admin/exchange-rates');
    return _asList(res);
  }

  Future<Map<String, dynamic>> createExchangeRate(Map<String, dynamic> body) async {
    final res = await _send('POST', '/admin/exchange-rates', body: body);
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Audit (admin)
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> audit({
    String? entityType,
    String? entityId,
    String? actorId,
    int page = 0,
    int size = 20,
  }) async {
    final res = await _send('GET', '/admin/audit', query: {
      'entityType': entityType,
      'entityId': entityId,
      'actorId': actorId,
      'page': page,
      'size': size,
    });
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Outbox & reconciliation (admin)
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> outbox({
    String? status,
    int page = 0,
    int size = 25,
  }) async {
    final res = await _send('GET', '/admin/outbox', query: {
      'status': status,
      'page': page,
      'size': size,
    });
    return _asMap(res);
  }

  Future<Map<String, dynamic>> outboxCounts() async {
    final res = await _send('GET', '/admin/outbox/counts');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> retryOutboxEvent(String eventId) async {
    final res = await _send(
        'POST', '/admin/outbox/${Uri.encodeComponent(eventId)}/retry');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> retryAllDeadLetters() async {
    final res = await _send('POST', '/admin/outbox/retry-dead-letters');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> reconcileLedger() async {
    final res = await _send('POST', '/admin/reconciliation/ledger');
    return _asMap(res);
  }

  Future<Map<String, dynamic>> pollPendingPayments() async {
    final res = await _send('POST', '/admin/reconciliation/payments');
    return _asMap(res);
  }

  // ---------------------------------------------------------------------------
  // Reports
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> kpi() async {
    final res = await _send('GET', '/reports/kpi');
    return _asMap(res);
  }

  Future<List<Map<String, dynamic>>> par() async {
    final res = await _send('GET', '/reports/par');
    return _asList(res);
  }

  Future<List<Map<String, dynamic>>> aging() async {
    final res = await _send('GET', '/reports/aging');
    return _asList(res);
  }

  Future<Map<String, dynamic>> collectionEfficiency({
    required String from,
    required String to,
  }) async {
    final res = await _send('GET', '/reports/collection-efficiency',
        query: {'from': from, 'to': to});
    return _asMap(res);
  }

  Future<List<Map<String, dynamic>>> agentLeaderboard({
    required String from,
    required String to,
  }) async {
    final res = await _send('GET', '/reports/agent-leaderboard',
        query: {'from': from, 'to': to});
    return _asList(res);
  }

  Future<String> fleetCsv({
    String? status,
    String? agentId,
    String? currency,
    String? planId,
    bool? offlineOnly,
    String? q,
  }) async {
    final res = await _send('GET', '/reports/fleet.csv', query: {
      'status': status,
      'agentId': agentId,
      'currency': currency,
      'planId': planId,
      'offlineOnly': offlineOnly,
      'q': q,
    });
    return res is String ? res : jsonEncode(res);
  }

  // ---------------------------------------------------------------------------
  // Customer KYC & Fraud Traceability (Admin + Field Agent)
  // ---------------------------------------------------------------------------

  Future<Map<String, dynamic>> uploadCustomerIdDocument(
    String customerId, {
    required String fileName,
    required String contentType,
    required Uint8List bytes,
  }) async {
    final res = await _send(
      'POST',
      '/agent/customers/${Uri.encodeComponent(customerId)}/id-document',
      body: <String, dynamic>{
        'fileName': fileName,
        'contentType': contentType,
        'base64Data': base64Encode(bytes),
      },
      timeout: _uploadTimeout,
    );
    return _asMap(res);
  }

  Future<Uint8List> fetchCustomerIdDocumentBytes(String customerId) async {
    final uri =
        _uri('/agent/customers/${Uri.encodeComponent(customerId)}/id-document');
    final resp = await _raw('GET', uri, _headers(auth: true), null,
        timeout: _uploadTimeout);
    if (resp.statusCode >= 200 && resp.statusCode < 300) {
      return resp.bodyBytes;
    }
    throw _problem(resp);
  }

  Future<Map<String, dynamic>> customerKycTrace(String customerId) async {
    final res = await _send(
      'GET',
      '/agent/customers/${Uri.encodeComponent(customerId)}/kyc',
    );
    return _asMap(res);
  }

  Future<List<Map<String, dynamic>>> traceCustomers(String query) async {
    final res = await _send(
      'GET',
      '/agent/customers/trace',
      query: <String, dynamic>{'q': query},
    );
    return _asList(res);
  }

  // ---------------------------------------------------------------------------

  Map<String, dynamic> _asMap(dynamic value) {
    if (value is Map) {
      return value.map((k, v) => MapEntry(k.toString(), v));
    }
    return <String, dynamic>{};
  }

  List<Map<String, dynamic>> _asList(dynamic value) {
    if (value is List) {
      return value
          .whereType<Object>()
          .map((e) => e is Map
              ? e.map((k, v) => MapEntry(k.toString(), v))
              : <String, dynamic>{})
          .toList();
    }
    return <Map<String, dynamic>>[];
  }
}
