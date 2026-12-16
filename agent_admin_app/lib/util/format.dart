import 'package:intl/intl.dart';

/// Defensive parsing helpers.
///
/// The backend may serialize money/quantities as JSON numbers *or* decimal
/// strings, and dates as ISO-8601 strings. These helpers tolerate both.
class J {
  J._();

  static String? strOrNull(dynamic v) {
    if (v == null) return null;
    final s = v.toString();
    return s.isEmpty ? null : s;
  }

  static String str(dynamic v, [String fallback = '']) => strOrNull(v) ?? fallback;

  static num? numOrNull(dynamic v) {
    if (v == null) return null;
    if (v is num) return v;
    if (v is String) {
      final s = v.trim();
      if (s.isEmpty) return null;
      return num.tryParse(s);
    }
    return null;
  }

  static double dbl(dynamic v, [double fallback = 0]) =>
      numOrNull(v)?.toDouble() ?? fallback;

  static int intg(dynamic v, [int fallback = 0]) {
    final n = numOrNull(v);
    if (n == null) return fallback;
    return n.toInt();
  }

  static bool boolean(dynamic v, [bool fallback = false]) {
    if (v is bool) return v;
    if (v is String) {
      final s = v.toLowerCase();
      if (s == 'true') return true;
      if (s == 'false') return false;
    }
    return fallback;
  }

  static DateTime? date(dynamic v) {
    if (v == null) return null;
    if (v is DateTime) return v;
    return DateTime.tryParse(v.toString());
  }

  static Map<String, dynamic> map(dynamic v) {
    if (v is Map) return v.map((k, val) => MapEntry(k.toString(), val));
    return <String, dynamic>{};
  }

  static List<Map<String, dynamic>> list(dynamic v) {
    if (v is List) {
      return v.map((e) => map(e)).toList();
    }
    return <Map<String, dynamic>>[];
  }
}

/// Formatting helpers for money, dates and percentages.
class Fmt {
  Fmt._();

  static final NumberFormat _money = NumberFormat('#,##0.00');
  static final NumberFormat _pct = NumberFormat('#,##0.0');

  /// Formats an amount with thousands separators, accepting num or String.
  static String money(dynamic value, [String? currency]) {
    final n = J.numOrNull(value);
    final text = n == null ? '—' : _money.format(n);
    return currency == null || currency.isEmpty ? text : '$text $currency';
  }

  static String percent(dynamic value) {
    final n = J.numOrNull(value);
    return n == null ? '—' : '${_pct.format(n)}%';
  }

  static String int(dynamic value) {
    final n = J.numOrNull(value);
    return n == null ? '—' : NumberFormat('#,##0').format(n);
  }

  static String date(dynamic value) {
    final d = J.date(value);
    if (d == null) return '—';
    return DateFormat('yyyy-MM-dd').format(d.toLocal());
  }

  static String dateTime(dynamic value) {
    final d = J.date(value);
    if (d == null) return '—';
    return DateFormat('yyyy-MM-dd HH:mm').format(d.toLocal());
  }

  /// yyyy-MM-dd string suitable for query params / request bodies.
  static String isoDate(DateTime d) => DateFormat('yyyy-MM-dd').format(d);

  static String isoDateTime(DateTime d) => d.toUtc().toIso8601String();
}

/// Normalizes a Zimbabwean mobile number (`077...`, `+263 77...`, `77...`)
/// to E.164 (`+263...`), or returns null when invalid.
String? normalizeZimbabwePhone(String raw) {
  var cleaned = raw.trim().replaceAll(RegExp(r'[\s\-()]+'), '');
  if (cleaned.startsWith('+')) {
    cleaned = cleaned.substring(1);
  } else if (cleaned.startsWith('00')) {
    cleaned = cleaned.substring(2);
  }
  if (cleaned.startsWith('0') && cleaned.length == 10) {
    cleaned = '263${cleaned.substring(1)}';
  } else if (cleaned.length == 9 && cleaned.startsWith('7')) {
    cleaned = '263$cleaned';
  }
  if (!RegExp(r'^263\d{9}$').hasMatch(cleaned)) {
    return null;
  }
  return '+$cleaned';
}
