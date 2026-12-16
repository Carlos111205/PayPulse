import 'package:shared_preferences/shared_preferences.dart';

import 'dpc_bridge.dart';

/// Monotonic "trusted time" anchored to the server.
///
/// Anchor `{serverEpochMillis, elapsedRealtimeMillis, bootCount,
/// wallClockMillis}` is persisted in [SharedPreferences]. Trusted time is:
///
/// ```
/// trusted_now = serverEpochMillis + (elapsedRealtime_now - elapsedRealtime_anchor)
/// ```
///
/// which is immune to wall-clock tampering while the device stays up. After a
/// reboot (`bootCount` changed / `elapsedRealtime` reset) it falls back to
/// `max(wallClock_now, highWatermark)`, and a monotonic ratchet means trusted
/// time can never move backwards — so setting the clock back cannot un-expire a
/// lock deadline.
class TrustedClock {
  TrustedClock(this._bridge, this._prefs);

  final DpcBridge _bridge;
  final SharedPreferences _prefs;

  static const String _kAnchorServer = 'clock.anchorServerEpochMillis';
  static const String _kAnchorElapsed = 'clock.anchorElapsedRealtimeMillis';
  static const String _kAnchorBoot = 'clock.anchorBootCount';
  static const String _kAnchorWall = 'clock.anchorWallClockMillis';
  static const String _kHighWater = 'clock.highWaterMark';

  bool get hasAnchor => _prefs.containsKey(_kAnchorServer);

  /// Persist a new anchor from a freshly verified server timestamp.
  Future<void> updateAnchor(
    int serverEpochMillis, {
    int? nextDueEpochMillis,
  }) async {
    final elapsed = await _bridge.getElapsedRealtimeMillis();
    final wall = await _bridge.getWallClockMillis();
    final boot = await _bridge.getBootCount();
    await _prefs.setInt(_kAnchorServer, serverEpochMillis);
    await _prefs.setInt(_kAnchorElapsed, elapsed);
    await _prefs.setInt(_kAnchorBoot, boot);
    await _prefs.setInt(_kAnchorWall, wall);
    await _raiseHighWater(serverEpochMillis);
    try {
      await _bridge.syncEncryptedTimestamp(
        serverEpochMillis: serverEpochMillis,
        nextDueEpochMillis: nextDueEpochMillis,
      );
    } catch (_) {
      // Encrypted native store is unavailable in headless/mocked tests.
    }
  }

  /// Compute the current trusted time (milliseconds since the Unix epoch).
  Future<int> trustedNowMillis() async {
    int? encryptedTrusted;
    try {
      final enc = await _bridge.getEncryptedTimestamp();
      final val = enc?['trustedEpochMillis'];
      if (val is num) encryptedTrusted = val.toInt();
    } catch (_) {
      // Ignore missing native channel in desktop/widget tests.
    }

    final server = _prefs.getInt(_kAnchorServer);
    if (server == null) {
      final wall = await _bridge.getWallClockMillis();
      return (encryptedTrusted != null && encryptedTrusted > wall)
          ? encryptedTrusted
          : wall;
    }

    final anchorElapsed = _prefs.getInt(_kAnchorElapsed) ?? 0;
    final anchorBoot = _prefs.getInt(_kAnchorBoot) ?? 0;
    final anchorWall = _prefs.getInt(_kAnchorWall) ?? 0;

    final bootNow = await _bridge.getBootCount();
    final elapsedNow = await _bridge.getElapsedRealtimeMillis();
    final wallNow = await _bridge.getWallClockMillis();

    int trusted;
    if (bootNow == anchorBoot && elapsedNow >= anchorElapsed) {
      trusted = server + (elapsedNow - anchorElapsed);
    } else {
      trusted = wallNow > anchorWall ? wallNow : anchorWall;
    }

    final highWater = _prefs.getInt(_kHighWater) ?? 0;
    if (trusted < highWater) trusted = highWater;
    if (trusted < server) trusted = server;
    if (encryptedTrusted != null && trusted < encryptedTrusted) {
      trusted = encryptedTrusted;
    }

    await _raiseHighWater(trusted);
    return trusted;
  }

  Future<void> _raiseHighWater(int value) async {
    final current = _prefs.getInt(_kHighWater) ?? 0;
    if (value > current) {
      await _prefs.setInt(_kHighWater, value);
    }
  }
}
