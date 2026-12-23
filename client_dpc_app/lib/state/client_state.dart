import 'dart:async';
import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../api/api_config.dart';
import '../api/device_api_client.dart';
import '../api/models.dart';
import '../native/dpc_bridge.dart';
import '../native/trusted_clock.dart';

enum PaymentFlowStage {
  idle,
  initiating,
  pendingPinPrompt,
  paymentConfirmed,
  balanceUpdated,
  failed,
}

class PaymentFlowState {
  const PaymentFlowState({
    this.stage = PaymentFlowStage.idle,
    this.paymentId,
    this.reference,
    this.instructions,
    this.browserUrl,
    this.error,
  });

  final PaymentFlowStage stage;
  final String? paymentId;
  final String? reference;
  final String? instructions;
  final String? browserUrl;
  final String? error;

  String get stageLabel => switch (stage) {
        PaymentFlowStage.idle => '',
        PaymentFlowStage.initiating => 'Connecting to payment gateway...',
        PaymentFlowStage.pendingPinPrompt => 'Pending PIN prompt on your phone',
        PaymentFlowStage.paymentConfirmed => 'Payment Confirmed',
        PaymentFlowStage.balanceUpdated => 'Balance Updated',
        PaymentFlowStage.failed => error ?? 'Payment could not be completed',
      };

  bool get isBusy =>
      stage == PaymentFlowStage.initiating ||
      stage == PaymentFlowStage.pendingPinPrompt ||
      stage == PaymentFlowStage.paymentConfirmed;
}

class ClientState {
  const ClientState({
    this.initialized = false,
    this.busy = false,
    this.session,
    this.contract,
    this.deviceId,
    this.effectiveStatus = 'UNAUTHENTICATED',
    this.offlineOverdueLocked = false,
    this.clockTamperDetected = false,
    this.kioskLockActive = false,
    this.uninstallReleased = false,
    this.error,
    this.paymentFlow = const PaymentFlowState(),
  });

  final bool initialized;
  final bool busy;
  final ClientSession? session;
  final ClientContract? contract;
  final String? deviceId;
  final String effectiveStatus; // UNAUTHENTICATED | ACTIVE | OVERDUE | COMPLETED
  final bool offlineOverdueLocked;
  final bool clockTamperDetected;
  final bool kioskLockActive;
  final bool uninstallReleased;
  final String? error;
  final PaymentFlowState paymentFlow;

  bool get isAuthenticated => session != null;

  ClientState copyWith({
    bool? initialized,
    bool? busy,
    ClientSession? session,
    bool clearSession = false,
    ClientContract? contract,
    bool clearContract = false,
    String? deviceId,
    String? effectiveStatus,
    bool? offlineOverdueLocked,
    bool? clockTamperDetected,
    bool? kioskLockActive,
    bool? uninstallReleased,
    String? error,
    bool clearError = false,
    PaymentFlowState? paymentFlow,
  }) =>
      ClientState(
        initialized: initialized ?? this.initialized,
        busy: busy ?? this.busy,
        session: clearSession ? null : (session ?? this.session),
        contract: clearContract ? null : (contract ?? this.contract),
        deviceId: deviceId ?? this.deviceId,
        effectiveStatus: effectiveStatus ?? this.effectiveStatus,
        offlineOverdueLocked:
            offlineOverdueLocked ?? this.offlineOverdueLocked,
        clockTamperDetected: clockTamperDetected ?? this.clockTamperDetected,
        kioskLockActive: kioskLockActive ?? this.kioskLockActive,
        uninstallReleased: uninstallReleased ?? this.uninstallReleased,
        error: clearError ? null : (error ?? this.error),
        paymentFlow: paymentFlow ?? this.paymentFlow,
      );
}

final dpcBridgeProvider = Provider<DpcBridge>((ref) => DpcBridge());

final deviceApiClientProvider = Provider<DeviceApiClient>((ref) {
  final bridge = ref.watch(dpcBridgeProvider);
  return DeviceApiClient(bridge: bridge);
});

final clientStateProvider =
    StateNotifierProvider<ClientStateNotifier, ClientState>((ref) {
  return ClientStateNotifier(
    bridge: ref.watch(dpcBridgeProvider),
    api: ref.watch(deviceApiClientProvider),
  );
});

class ClientStateNotifier extends StateNotifier<ClientState> {
  ClientStateNotifier({
    required DpcBridge bridge,
    required DeviceApiClient api,
    SharedPreferences? prefs,
  })  : _bridge = bridge,
        _api = api,
        _prefsOverride = prefs,
        super(const ClientState());

  static const String _kClientSession = 'client.session';
  static const String _kClientContract = 'client.contract';
  static const String _kServerBaseUrl = 'server.baseUrl';
  static const String _kLegacyDeviceId = 'device.deviceId';

  final DpcBridge _bridge;
  final DeviceApiClient _api;
  final SharedPreferences? _prefsOverride;

  SharedPreferences? _prefs;
  TrustedClock? _clock;
  Timer? _pollTimer;
  bool _disposed = false;

  Future<SharedPreferences> _ensurePrefs() async {
    if (_prefs != null) return _prefs!;
    _prefs = _prefsOverride ?? await SharedPreferences.getInstance();
    _clock = TrustedClock(_bridge, _prefs!);
    return _prefs!;
  }

  Future<void> bootstrap() async {
    final prefs = await _ensurePrefs();
    final savedUrl = prefs.getString(_kServerBaseUrl);
    if (savedUrl != null && savedUrl.isNotEmpty) {
      ApiConfig.override(savedUrl);
    }

    final resolvedDeviceId = await _resolveDeviceIdentifier(prefs);
    final rawSession = prefs.getString(_kClientSession);
    final rawContract = prefs.getString(_kClientContract);

    ClientSession? session;
    ClientContract? contract;

    if (rawSession != null && rawSession.isNotEmpty) {
      try {
        session =
            ClientSession.fromJson(jsonDecode(rawSession) as Map<String, dynamic>);
      } catch (_) {}
    }
    if (rawContract != null && rawContract.isNotEmpty) {
      try {
        contract = ClientContract.fromJson(
            jsonDecode(rawContract) as Map<String, dynamic>);
      } catch (_) {}
    }

    if (session == null) {
      if (!_disposed) {
        state = state.copyWith(
          initialized: true,
          deviceId: resolvedDeviceId,
          effectiveStatus: 'UNAUTHENTICATED',
        );
      }
      return;
    }

    state = state.copyWith(
      initialized: true,
      session: session,
      contract: contract,
      deviceId: resolvedDeviceId ?? session.deviceId,
    );

    await _applyOfflineEnforcement();
    await refreshContract(silent: true);
  }

  Future<String?> _resolveDeviceIdentifier(SharedPreferences prefs) async {
    final enrolledId = prefs.getString(_kLegacyDeviceId);
    if (enrolledId != null && enrolledId.isNotEmpty) {
      return enrolledId;
    }
    final hardwareId = await _bridge.getHardwareDeviceId();
    if (hardwareId != null && hardwareId.isNotEmpty) {
      return hardwareId;
    }
    return null;
  }

  Future<bool> loginWithPhone(
    String rawPhone, {
    String? deviceIdOverride,
  }) async {
    final normalized = normalizeZimbabwePhone(rawPhone);
    if (normalized == null) {
      state = state.copyWith(
        error: 'Please enter a valid mobile number (e.g. 077 123 4567 or +263 77 123 4567).',
      );
      return false;
    }

    final prefs = await _ensurePrefs();
    final candidateDeviceId = (deviceIdOverride?.trim().isNotEmpty ?? false)
        ? deviceIdOverride!.trim()
        : (await _resolveDeviceIdentifier(prefs)) ?? '';

    if (candidateDeviceId.isEmpty) {
      state = state.copyWith(
        error: 'No active plan found for this number. Please check the number or contact support.',
      );
      return false;
    }

    state = state.copyWith(busy: true, clearError: true);
    try {
      final session = await _api.clientLogin(
        phoneNumber: normalized,
        deviceId: candidateDeviceId,
      );
      await prefs.setString(_kClientSession, jsonEncode(session.toJson()));
      await _clock?.updateAnchor(session.serverEpochMillis);

      state = state.copyWith(
        session: session,
        deviceId: candidateDeviceId,
        busy: false,
        clearError: true,
      );

      await refreshContract();
      return true;
    } on ApiException catch (e) {
      final friendly = (e.statusCode == 401 ||
              e.statusCode == 403 ||
              e.statusCode == 404)
          ? 'No active plan found for this number. Please check the number or contact support.'
          : e.message;
      state = state.copyWith(
        busy: false,
        error: friendly,
      );
      return false;
    } catch (_) {
      state = state.copyWith(
        busy: false,
        error: 'Unable to connect right now. Please check your data connection and try again.',
      );
      return false;
    }
  }

  Future<void> refreshContract({bool silent = false}) async {
    final session = state.session;
    if (session == null) return;
    final prefs = await _ensurePrefs();

    if (!silent) {
      state = state.copyWith(busy: true, clearError: true);
    }

    try {
      final contract = await _api.fetchClientContract(
        phoneE164: session.phoneE164,
        accessToken: session.accessToken,
      );
      await prefs.setString(_kClientContract, jsonEncode(contract.toJson()));

      final dueMillis = contract.overdueAt?.millisecondsSinceEpoch ??
          contract.nextDueDate?.millisecondsSinceEpoch;
      await _clock?.updateAnchor(
        contract.serverEpochMillis,
        nextDueEpochMillis: contract.isCompleted ? 0 : dueMillis,
      );

      state = state.copyWith(
        busy: false,
        contract: contract,
        clearError: true,
      );
      await _applyContractEnforcement(contract);
    } catch (e) {
      state = state.copyWith(
        busy: false,
        error: silent ? null : e.toString(),
      );
      await _applyOfflineEnforcement();
    }
  }

  /// Offline tamper-resilient enforcement using [TrustedClock] + native
  /// `EncryptedTimestampStore`.
  Future<void> _applyOfflineEnforcement() async {
    final contract = state.contract;
    if (contract == null) return;

    if (contract.isCompleted || contract.uninstallAllowed) {
      await _applyContractEnforcement(contract);
      return;
    }

    final clock = _clock;
    int nowMillis = DateTime.now().millisecondsSinceEpoch;
    bool tampered = false;
    bool overdueOffline = contract.isOverdue;

    if (clock != null) {
      nowMillis = await clock.trustedNowMillis();
    }

    final encState = await _bridge.getEncryptedTimestamp();
    if (encState != null) {
      if (encState['clockTampered'] == true) {
        tampered = true;
      }
      if (encState['isOverdue'] == true) {
        overdueOffline = true;
      }
    }

    final wallMillis = DateTime.now().millisecondsSinceEpoch;
    if (wallMillis + 60000 < nowMillis) {
      tampered = true;
    }

    final dueMs = contract.overdueAt?.millisecondsSinceEpoch ??
        contract.nextDueDate?.millisecondsSinceEpoch;
    if (dueMs != null && nowMillis > dueMs) {
      overdueOffline = true;
    }

    if (overdueOffline) {
      await _engageKioskLock();
      if (!_disposed) {
        state = state.copyWith(
          effectiveStatus: 'OVERDUE',
          offlineOverdueLocked: true,
          clockTamperDetected: tampered,
          kioskLockActive: true,
        );
      }
    } else {
      await _bridge.enforceActivePolicies();
      await _bridge.setUninstallBlocked(true);
      if (!_disposed) {
        state = state.copyWith(
          effectiveStatus: 'ACTIVE',
          offlineOverdueLocked: false,
          clockTamperDetected: tampered,
          kioskLockActive: false,
        );
      }
    }
  }

  Future<void> _applyContractEnforcement(ClientContract contract) async {
    if (contract.isCompleted || contract.uninstallAllowed) {
      await _bridge.completeContractAndRelease();
      if (!_disposed) {
        state = state.copyWith(
          effectiveStatus: 'COMPLETED',
          offlineOverdueLocked: false,
          kioskLockActive: false,
          uninstallReleased: true,
        );
      }
      return;
    }

    if (contract.isOverdue) {
      await _engageKioskLock();
      if (!_disposed) {
        state = state.copyWith(
          effectiveStatus: 'OVERDUE',
          offlineOverdueLocked: false,
          kioskLockActive: true,
          uninstallReleased: false,
        );
      }
      return;
    }

    await _bridge.stopKioskLock();
    await _bridge.enforceActivePolicies();
    await _bridge.setUninstallBlocked(true);
    if (!_disposed) {
      state = state.copyWith(
        effectiveStatus: 'ACTIVE',
        offlineOverdueLocked: false,
        kioskLockActive: false,
        uninstallReleased: false,
      );
    }
  }

  Future<void> _engageKioskLock() async {
    await _bridge.enforceActivePolicies();
    await _bridge.setUninstallBlocked(true);
    await _bridge.startKioskLock(
      message:
          'Payment Overdue. Please complete your weekly installment to unlock and continue using your phone.',
    );
  }

  Future<void> initiateWeeklyPayment({
    double? amount,
    String? payerMsisdn,
    String gateway = 'ECOCASH',
  }) async {
    final session = state.session;
    final contract = state.contract;
    if (session == null || contract == null) return;
    if (contract.isCompleted) return;

    _pollTimer?.cancel();
    state = state.copyWith(
      paymentFlow: const PaymentFlowState(stage: PaymentFlowStage.initiating),
    );

    try {
      final targetAmount = amount ??
          (contract.installmentAmount > contract.remainingBalance
              ? contract.remainingBalance
              : contract.installmentAmount);

      final init = await _api.initiateUnifiedPayment(
        accessToken: session.accessToken,
        contractId: contract.contractId,
        amount: targetAmount,
        payerMsisdn: (payerMsisdn == null || payerMsisdn.trim().isEmpty)
            ? session.phoneE164
            : payerMsisdn.trim(),
        gateway: gateway,
      );

      final pid = init.paymentId;
      state = state.copyWith(
        paymentFlow: PaymentFlowState(
          stage: PaymentFlowStage.pendingPinPrompt,
          paymentId: pid,
          reference: init.reference,
          instructions: init.instructions,
          browserUrl: init.browserUrl,
        ),
      );

      if (pid != null && pid.isNotEmpty) {
        _startPaymentStatusPolling(pid);
      }
    } catch (e) {
      state = state.copyWith(
        paymentFlow: PaymentFlowState(
          stage: PaymentFlowStage.failed,
          error: e.toString(),
        ),
      );
    }
  }

  void _startPaymentStatusPolling(String paymentId) {
    _pollTimer?.cancel();
    var attempts = 0;
    _pollTimer = Timer.periodic(const Duration(seconds: 3), (timer) async {
      attempts++;
      if (_disposed || attempts > 20) {
        timer.cancel();
        return;
      }
      await checkActivePaymentStatus(paymentId);
    });
  }

  Future<void> checkActivePaymentStatus([String? paymentIdOverride]) async {
    final session = state.session;
    final pid = paymentIdOverride ?? state.paymentFlow.paymentId;
    if (session == null || pid == null || pid.isEmpty) return;

    try {
      final result = await _api.fetchPaymentStatus(
        accessToken: session.accessToken,
        paymentId: pid,
      );
      if (result.isPaid) {
        _pollTimer?.cancel();
        state = state.copyWith(
          paymentFlow: PaymentFlowState(
            stage: PaymentFlowStage.paymentConfirmed,
            paymentId: pid,
            reference: result.reference,
          ),
        );
        await refreshContract(silent: true);
        if (!_disposed) {
          state = state.copyWith(
            paymentFlow: PaymentFlowState(
              stage: PaymentFlowStage.balanceUpdated,
              paymentId: pid,
              reference: result.reference,
            ),
          );
        }
      } else if (result.isFailed) {
        _pollTimer?.cancel();
        if (!_disposed) {
          state = state.copyWith(
            paymentFlow: PaymentFlowState(
              stage: PaymentFlowStage.failed,
              paymentId: pid,
              reference: result.reference,
              error: 'Payment status: ${result.status}',
            ),
          );
        }
      }
    } catch (_) {
      // Keep polling silently on transient network hiccups.
    }
  }

  void resetPaymentFlow() {
    _pollTimer?.cancel();
    state = state.copyWith(paymentFlow: const PaymentFlowState());
  }

  Future<void> releaseDeviceOnCompletion() async {
    await _bridge.completeContractAndRelease();
    if (!_disposed) {
      state = state.copyWith(uninstallReleased: true, kioskLockActive: false);
    }
  }

  Future<void> openEmergencyDialer([String number = '+263774664666']) =>
      _bridge.openDeviceControlEmergencyDialer(number: number);

  Future<void> setServerUrl(String url) async {
    final prefs = await _ensurePrefs();
    ApiConfig.override(url);
    await prefs.setString(_kServerBaseUrl, ApiConfig.baseUrl);
  }

  Future<void> signOut() async {
    if (state.effectiveStatus == 'OVERDUE') return;
    _pollTimer?.cancel();
    final prefs = await _ensurePrefs();
    await prefs.remove(_kClientSession);
    await prefs.remove(_kClientContract);
    state = state.copyWith(
      clearSession: true,
      clearContract: true,
      effectiveStatus: 'UNAUTHENTICATED',
      kioskLockActive: false,
      offlineOverdueLocked: false,
      clearError: true,
      paymentFlow: const PaymentFlowState(),
    );
  }

  @override
  void dispose() {
    _disposed = true;
    _pollTimer?.cancel();
    super.dispose();
  }
}
