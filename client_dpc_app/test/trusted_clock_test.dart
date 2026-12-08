import 'package:client_dpc_app/native/dpc_bridge.dart';
import 'package:client_dpc_app/native/trusted_clock.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _FakeBridge extends DpcBridge {
  int wall = 1700000000000;
  int elapsed = 100000;
  int boot = 1;

  @override
  Future<int> getWallClockMillis() async => wall;

  @override
  Future<int> getElapsedRealtimeMillis() async => elapsed;

  @override
  Future<int> getBootCount() async => boot;
}

void main() {
  test('computes monotonic time on same boot ignoring wall clock rollback', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final prefs = await SharedPreferences.getInstance();
    final bridge = _FakeBridge();
    final clock = TrustedClock(bridge, prefs);

    await clock.updateAnchor(1700000000000);
    bridge.elapsed = 160000; // +60s elapsed
    bridge.wall = 1600000000000; // user rolled wall clock way back

    final now = await clock.trustedNowMillis();
    expect(now, 1700000060000);
  });

  test('ratchets monotonically across reboot when wall clock moves backwards', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final prefs = await SharedPreferences.getInstance();
    final bridge = _FakeBridge();
    final clock = TrustedClock(bridge, prefs);

    await clock.updateAnchor(1700000000000);
    bridge.elapsed = 200000; // +100s
    expect(await clock.trustedNowMillis(), 1700000100000);

    // Reboot: boot count increases, elapsed resets, wall clock rolled back
    bridge.boot = 2;
    bridge.elapsed = 5000;
    bridge.wall = 1650000000000;

    final afterReboot = await clock.trustedNowMillis();
    expect(afterReboot, 1700000100000);
  });
}
