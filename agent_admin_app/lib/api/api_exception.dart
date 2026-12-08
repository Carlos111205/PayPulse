/// A typed error surfaced by [ApiClient].
///
/// Parsed from an RFC7807 `application/problem+json` body when available.
class ApiException implements Exception {
  ApiException(this.message, {this.code, this.status});

  /// Human readable message (problem `detail`/`title`, or a fallback).
  final String message;

  /// Backend problem `code` (if any).
  final String? code;

  /// HTTP status code (if any).
  final int? status;

  bool get isUnauthorized => status == 401;
  bool get isForbidden => status == 403;
  bool get isNotFound => status == 404;

  @override
  String toString() {
    final parts = <String>[];
    if (status != null) parts.add('HTTP $status');
    if (code != null && code!.isNotEmpty) parts.add(code!);
    parts.add(message);
    return parts.join(': ');
  }
}
