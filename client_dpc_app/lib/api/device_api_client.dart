import 'dart:convert';
import 'dart:math';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:http/http.dart' as http;

import '../native/dpc_bridge.dart';
import 'api_config.dart';
import 'models.dart';

/// Raised for non-2xx API responses (parses `application/problem+json`).
class ApiException implements Exception {
  ApiException(this.message, {this.statusCode, this.code});

  final String message;
  final int? statusCode;
  final String? code;

  @override
  String toString() => code == null ? message : '$code: $message';
}

/// Signs and sends every device-bound request, and verifies server-signed
/// leases and commands.
///
/// Canonical string signed for each `/api/v1/device/...` request (UTF-8):
///
/// ```
/// METHOD "\n" requestPath "\n" queryStringOrEmpty "\n"
/// timestampEpochSeconds "\n" nonce "\n" base64(sha256(bodyBytes))
/// ```
///
/// sent as headers `X-Device-Id`, `X-Device-Timestamp`, `X-Device-Nonce`
/// (random base64url) and `X-Device-Signature` (base64 DER).
class DeviceApiClient {
  DeviceApiClient({String? baseUrl, http.Client? httpClient, DpcBridge? bridge})
      : baseUrl = baseUrl ?? ApiConfig.baseUrl,
        _http = httpClient ?? http.Client(),
        _bridge = bridge ?? DpcBridge();

  final String baseUrl;
  final http.Client _http;
  final DpcBridge _bridge;
  final Random _random = Random.secure();

  /// The enrolled device id; required for every signed request.
  String? deviceId;

  /// Server signing public keys, indexed by `kid`.
  Map<String, String> serverKeys = <String, String>{};

  DpcBridge get bridge => _bridge;

  // -- Enrollment / keys -----------------------------------------------------

  /// Redeem an enrollment token (public endpoint — not device-signed).
  Future<EnrollmentResult> redeem({
    required String token,
    required String devicePublicKey,
    String? attestationSummary,
    String? fcmToken,
    String? osVersion,
    String? dpcVersion,
  }) async {
    final response = await _send(
      'POST',
      '/api/v1/enrollment/redeem',
      sign: false,
      body: <String, dynamic>{
        'token': token,
        'devicePublicKey': devicePublicKey,
        'attestationSummary': ?attestationSummary,
        'fcmToken': ?fcmToken,
        'osVersion': ?osVersion,
        'dpcVersion': ?dpcVersion,
      },
    );
    _ensureSuccess(response);
    final result = EnrollmentResult.fromJson(_decodeMap(response.body));
    deviceId = result.deviceId;
    return result;
  }

  /// Fetch (and cache) the server's signing public keys.
  Future<ServerKeys> fetchServerKeys() async {
    final response = await _send('GET', '/api/v1/public/keys', sign: false);
    _ensureSuccess(response);
    final keys = ServerKeys.fromJson(_decodeMap(response.body));
    serverKeys = keys.keys;
    return keys;
  }

  // -- Device-authenticated --------------------------------------------------

  Future<HeartbeatResponse> heartbeat(Map<String, dynamic> telemetry) async {
    final response = await _send('POST', '/api/v1/device/heartbeat', body: telemetry);
    _ensureSuccess(response);
    return HeartbeatResponse.fromJson(_decodeMap(response.body));
  }

  Future<HeartbeatResponse> fetchState() async {
    final response = await _send('GET', '/api/v1/device/state');
    _ensureSuccess(response);
    return HeartbeatResponse.fromJson(_decodeMap(response.body));
  }

  Future<void> ackCommand(String commandId) async {
    final response = await _send(
      'POST',
      '/api/v1/device/commands/${Uri.encodeComponent(commandId)}/ack',
    );
    _ensureSuccess(response);
  }

  Future<void> failCommand(String commandId) async {
    final response = await _send(
      'POST',
      '/api/v1/device/commands/${Uri.encodeComponent(commandId)}/fail',
    );
    _ensureSuccess(response);
  }

  Future<void> reportEvent(String type, Map<String, dynamic> payload) async {
    final response = await _send(
      'POST',
      '/api/v1/device/events',
      body: <String, dynamic>{'type': type, 'payload': payload},
    );
    _ensureSuccess(response);
  }

  Future<PaymentInitiation> initiatePayment({
    num? amount,
    String? payerMsisdn,
    String? payerEmail,
  }) async {
    final response = await _send(
      'POST',
      '/api/v1/device/payments/initiate',
      body: <String, dynamic>{
        'amount': ?amount,
        if (payerMsisdn != null && payerMsisdn.isNotEmpty) 'payerMsisdn': payerMsisdn,
        if (payerEmail != null && payerEmail.isNotEmpty) 'payerEmail': payerEmail,
      },
    );
    _ensureSuccess(response);
    return PaymentInitiation.fromJson(_decodeMap(response.body));
  }

  // -- Server signature verification ----------------------------------------

  /// Verify the policy-lease signature (`SHA256withECDSA` over the exact lease
  /// JSON bytes) using the server key for [kid].
  Future<bool> verifyLease({
    required String kid,
    required String leaseJson,
    required String leaseSignature,
  }) async {
    final pem = _keyFor(kid);
    if (pem == null) return false;
    return _bridge.verifyUtf8(
      publicKeyPem: pem,
      text: leaseJson,
      signatureBase64: leaseSignature,
    );
  }

  /// Verify a command envelope signature over
  /// `commandId "\n" type "\n" issuedAt "\n" expiresAt "\n" payload`
  /// (nulls treated as empty strings).
  Future<bool> verifyCommand(SignedCommand command) async {
    final pem = _keyFor(command.kid);
    if (pem == null) return false;
    final canonical = <String>[
      command.commandId,
      command.type,
      command.issuedAt ?? '',
      command.expiresAt ?? '',
      command.payload ?? '',
    ].join('\n');
    return _bridge.verifyUtf8(
      publicKeyPem: pem,
      text: canonical,
      signatureBase64: command.signature,
    );
  }

  String? _keyFor(String? kid) {
    if (kid != null && serverKeys.containsKey(kid)) return serverKeys[kid];
    if (serverKeys.isNotEmpty) return serverKeys.values.first;
    return null;
  }

  // -- Client Portal Auth, Dashboard Contract & Unified Payments -------------

  Future<ClientSession> clientLogin({
    required String phoneNumber,
    required String deviceId,
  }) async {
    final response = await _send(
      'POST',
      '/api/v1/client/auth',
      sign: false,
      body: <String, dynamic>{
        'phoneNumber': phoneNumber,
        'deviceId': deviceId,
      },
    );
    _ensureSuccess(response);
    return ClientSession.fromJson(_decodeMap(response.body));
  }

  Future<ClientContract> fetchClientContract({
    required String phoneE164,
    required String accessToken,
  }) async {
    final encoded = Uri.encodeComponent(phoneE164);
    final response = await _send(
      'GET',
      '/api/v1/client/contract/$encoded',
      sign: false,
      headers: <String, String>{'Authorization': 'Bearer $accessToken'},
    );
    _ensureSuccess(response);
    return ClientContract.fromJson(_decodeMap(response.body));
  }

  Future<PaymentInitiation> initiateUnifiedPayment({
    required String accessToken,
    required String contractId,
    double? amount,
    String? payerMsisdn,
    String? payerEmail,
    String? gateway,
  }) async {
    final response = await _send(
      'POST',
      '/api/v1/client/payments/initiate',
      sign: false,
      headers: <String, String>{'Authorization': 'Bearer $accessToken'},
      body: <String, dynamic>{
        'contractId': contractId,
        if (amount != null && amount > 0) 'amount': amount,
        if (payerMsisdn != null && payerMsisdn.isNotEmpty)
          'payerMsisdn': payerMsisdn,
        if (payerEmail != null && payerEmail.isNotEmpty)
          'payerEmail': payerEmail,
        if (gateway != null && gateway.isNotEmpty) 'gateway': gateway,
      },
    );
    _ensureSuccess(response);
    return PaymentInitiation.fromJson(_decodeMap(response.body));
  }

  Future<ClientPaymentStatus> fetchPaymentStatus({
    required String accessToken,
    required String paymentId,
  }) async {
    final response = await _send(
      'GET',
      '/api/v1/client/payments/$paymentId/status',
      sign: false,
      headers: <String, String>{'Authorization': 'Bearer $accessToken'},
    );
    _ensureSuccess(response);
    return ClientPaymentStatus.fromJson(_decodeMap(response.body));
  }

  // -- Internals -------------------------------------------------------------

  Future<http.Response> _send(
    String method,
    String path, {
    Object? body,
    bool sign = true,
    Map<String, String>? headers,
  }) async {
    final uri = Uri.parse('$baseUrl$path');
    final bodyBytes =
        body == null ? Uint8List(0) : Uint8List.fromList(utf8.encode(jsonEncode(body)));

    final request = http.Request(method, uri);
    if (body != null) {
      request.headers['Content-Type'] = 'application/json; charset=utf-8';
    }
    if (headers != null) {
      request.headers.addAll(headers);
    }

    if (sign) {
      final id = deviceId;
      if (id == null) {
        throw ApiException('Device is not enrolled (missing deviceId)');
      }
      final timestamp = (DateTime.now().millisecondsSinceEpoch ~/ 1000).toString();
      final nonce = _randomNonce();
      final bodyHash = base64.encode(sha256.convert(bodyBytes).bytes);
      final query = uri.hasQuery ? uri.query : '';
      final canonical =
          '$method\n${uri.path}\n$query\n$timestamp\n$nonce\n$bodyHash';
      final signature = await _bridge.signUtf8(canonical);
      request.headers['X-Device-Id'] = id;
      request.headers['X-Device-Timestamp'] = timestamp;
      request.headers['X-Device-Nonce'] = nonce;
      request.headers['X-Device-Signature'] = signature;
    }

    request.bodyBytes = bodyBytes;
    final streamed = await _http.send(request);
    return http.Response.fromStream(streamed);
  }

  String _randomNonce() {
    final bytes = List<int>.generate(32, (_) => _random.nextInt(256));
    return base64Url.encode(bytes).replaceAll('=', '');
  }

  Map<String, dynamic> _decodeMap(String body) {
    if (body.isEmpty) return <String, dynamic>{};
    final decoded = jsonDecode(body);
    return decoded is Map<String, dynamic> ? decoded : <String, dynamic>{};
  }

  void _ensureSuccess(http.Response response) {
    if (response.statusCode >= 200 && response.statusCode < 300) return;
    String? code;
    var message = 'HTTP ${response.statusCode}';
    try {
      final decoded = jsonDecode(response.body);
      if (decoded is Map<String, dynamic>) {
        code = decoded['code'] as String?;
        message = (decoded['detail'] as String?) ??
            (decoded['title'] as String?) ??
            message;
      }
    } catch (_) {
      if (response.body.isNotEmpty) message = response.body;
    }
    throw ApiException(message, statusCode: response.statusCode, code: code);
  }

  void close() => _http.close();
}
