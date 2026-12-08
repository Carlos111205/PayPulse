import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

/// A locally recorded device event.
class LocalEvent {
  LocalEvent({
    required this.type,
    required this.timestampMillis,
    this.payload = const <String, dynamic>{},
    this.reported = false,
  });

  final String type;
  final int timestampMillis;
  final Map<String, dynamic> payload;
  bool reported;

  DateTime get timestamp => DateTime.fromMillisecondsSinceEpoch(timestampMillis);

  Map<String, dynamic> toJson() => <String, dynamic>{
        'type': type,
        'timestampMillis': timestampMillis,
        'payload': payload,
        'reported': reported,
      };

  factory LocalEvent.fromJson(Map<String, dynamic> json) => LocalEvent(
        type: '${json['type']}',
        timestampMillis: (json['timestampMillis'] as num?)?.toInt() ?? 0,
        payload: json['payload'] is Map
            ? (json['payload'] as Map).map((k, v) => MapEntry('$k', v))
            : <String, dynamic>{},
        reported: json['reported'] as bool? ?? false,
      );
}

/// Persists the append-most-recent event list in [SharedPreferences].
class LocalEventLog {
  LocalEventLog(this._prefs);

  final SharedPreferences _prefs;

  static const String _key = 'event.log';
  static const int _maxEntries = 200;

  List<LocalEvent> load() {
    final raw = _prefs.getString(_key);
    if (raw == null || raw.isEmpty) return <LocalEvent>[];
    try {
      final decoded = jsonDecode(raw) as List<dynamic>;
      return decoded
          .whereType<Map>()
          .map((e) => LocalEvent.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    } catch (_) {
      return <LocalEvent>[];
    }
  }

  Future<List<LocalEvent>> save(List<LocalEvent> events) async {
    final trimmed = events.length > _maxEntries
        ? events.sublist(0, _maxEntries)
        : events;
    await _prefs.setString(
      _key,
      jsonEncode(trimmed.map((e) => e.toJson()).toList()),
    );
    return trimmed;
  }
}
