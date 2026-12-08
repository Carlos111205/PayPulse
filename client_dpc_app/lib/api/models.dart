// Data models mirroring the PayPulse backend device contract (`/api/v1`).

DateTime? _parseDate(Object? value) =>
    value is String ? DateTime.tryParse(value) : null;

int _asInt(Object? value, int fallback) =>
    value is num ? value.toInt() : fallback;

/// A money amount (`{amount, currency}`).
class AmountDue {
  const AmountDue({required this.amount, required this.currency});

  final String amount;
  final String currency;

  factory AmountDue.fromJson(Map<String, dynamic> json) => AmountDue(
        amount: '${json['amount'] ?? ''}',
        currency: '${json['currency'] ?? ''}',
      );

  @override
  String toString() => '$currency $amount';
}

/// The signed policy lease payload.
///
/// The DPC never re-serialises this; it verifies the signature over the exact
/// received bytes ([leaseJson]) and reads fields for enforcement/UI.
class PolicyLease {
  const PolicyLease({
    required this.v,
    this.deviceId,
    this.contractReference,
    this.imei,
    this.lockStatus,
    this.lockReason,
    this.nextDueDate,
    this.amountDue,
    this.graceUntil,
    this.temporaryUnlockUntil,
    required this.serverEpochMillis,
    this.leaseIssuedAt,
    this.leaseExpiresAt,
    required this.heartbeatIntervalMinutes,
    required this.maxOfflineDays,
    required this.allowEmergencyCalls,
    this.ussdEcocash,
    this.ussdInnbucks,
    this.supportPhone,
    this.apkUrl,
    this.apkSignatureChecksum,
    this.adminComponent,
  });

  final int v;
  final String? deviceId;
  final String? contractReference;
  final String? imei;
  final String? lockStatus;
  final String? lockReason;
  final String? nextDueDate;
  final AmountDue? amountDue;
  final String? graceUntil;
  final String? temporaryUnlockUntil;
  final int serverEpochMillis;
  final String? leaseIssuedAt;
  final String? leaseExpiresAt;
  final int heartbeatIntervalMinutes;
  final int maxOfflineDays;
  final bool allowEmergencyCalls;
  final String? ussdEcocash;
  final String? ussdInnbucks;
  final String? supportPhone;
  final String? apkUrl;
  final String? apkSignatureChecksum;
  final String? adminComponent;

  DateTime? get graceUntilDate => _parseDate(graceUntil);
  DateTime? get nextDueDateDate => _parseDate(nextDueDate);
  DateTime? get leaseExpiryDate => _parseDate(leaseExpiresAt);

  bool get isPermanentlyUnlocked => lockStatus == 'UNLOCKED_PERMANENT';

  factory PolicyLease.fromJson(Map<String, dynamic> json) {
    final rawAmount = json['amountDue'];
    return PolicyLease(
      v: _asInt(json['v'], 0),
      deviceId: json['deviceId'] as String?,
      contractReference: json['contractReference'] as String?,
      imei: json['imei'] as String?,
      lockStatus: json['lockStatus'] as String?,
      lockReason: json['lockReason'] as String?,
      nextDueDate: json['nextDueDate'] as String?,
      amountDue: rawAmount is Map ? AmountDue.fromJson(Map<String, dynamic>.from(rawAmount)) : null,
      graceUntil: json['graceUntil'] as String?,
      temporaryUnlockUntil: json['temporaryUnlockUntil'] as String?,
      serverEpochMillis: _asInt(json['serverEpochMillis'], 0),
      leaseIssuedAt: json['leaseIssuedAt'] as String?,
      leaseExpiresAt: json['leaseExpiresAt'] as String?,
      heartbeatIntervalMinutes: _asInt(json['heartbeatIntervalMinutes'], 15),
      maxOfflineDays: _asInt(json['maxOfflineDays'], 7),
      allowEmergencyCalls: json['allowEmergencyCalls'] as bool? ?? false,
      ussdEcocash: json['ussdEcocash'] as String?,
      ussdInnbucks: json['ussdInnbucks'] as String?,
      supportPhone: json['supportPhone'] as String?,
      apkUrl: json['apkUrl'] as String?,
      apkSignatureChecksum: json['apkSignatureChecksum'] as String?,
      adminComponent: json['adminComponent'] as String?,
    );
  }
}

/// A signed command envelope.
class SignedCommand {
  const SignedCommand({
    required this.kid,
    required this.commandId,
    required this.type,
    this.payload,
    this.issuedAt,
    this.expiresAt,
    required this.signature,
  });

  final String kid;
  final String commandId;
  final String type;
  final String? payload;
  final String? issuedAt;
  final String? expiresAt;
  final String signature;

  factory SignedCommand.fromJson(Map<String, dynamic> json) => SignedCommand(
        kid: '${json['kid'] ?? ''}',
        commandId: '${json['commandId'] ?? ''}',
        type: '${json['type'] ?? ''}',
        payload: json['payload'] as String?,
        issuedAt: json['issuedAt'] as String?,
        expiresAt: json['expiresAt'] as String?,
        signature: '${json['signature'] ?? ''}',
      );
}

/// Response to `POST /device/heartbeat` and `GET /device/state`.
class HeartbeatResponse {
  const HeartbeatResponse({
    required this.kid,
    required this.lease,
    required this.leaseJson,
    required this.leaseSignature,
    this.leaseExpiresAt,
    required this.commands,
  });

  final String kid;
  final PolicyLease lease;
  final String leaseJson;
  final String leaseSignature;
  final String? leaseExpiresAt;
  final List<SignedCommand> commands;

  factory HeartbeatResponse.fromJson(Map<String, dynamic> json) {
    final rawCommands = json['commands'];
    final commands = rawCommands is List
        ? rawCommands
            .whereType<Map>()
            .map((c) => SignedCommand.fromJson(Map<String, dynamic>.from(c)))
            .toList()
        : <SignedCommand>[];
    return HeartbeatResponse(
      kid: '${json['kid'] ?? ''}',
      lease: PolicyLease.fromJson(Map<String, dynamic>.from(json['lease'] as Map)),
      leaseJson: '${json['leaseJson'] ?? ''}',
      leaseSignature: '${json['leaseSignature'] ?? ''}',
      leaseExpiresAt: json['leaseExpiresAt'] as String?,
      commands: commands,
    );
  }
}

/// Response to `GET /public/keys`.
class ServerKeys {
  const ServerKeys({required this.kid, required this.keys});

  final String kid;
  final Map<String, String> keys;

  factory ServerKeys.fromJson(Map<String, dynamic> json) {
    final raw = json['keys'];
    final keys = raw is Map
        ? raw.map((k, v) => MapEntry('$k', '$v'))
        : <String, String>{};
    return ServerKeys(kid: '${json['kid'] ?? ''}', keys: keys);
  }
}

/// Response to `POST /enrollment/redeem`.
class EnrollmentResult {
  const EnrollmentResult({
    required this.deviceId,
    this.contractReference,
    this.imei,
    required this.leaseKid,
    required this.lease,
    required this.leaseSignature,
    this.leaseExpiresAt,
  });

  final String deviceId;
  final String? contractReference;
  final String? imei;
  final String leaseKid;
  final String lease;
  final String leaseSignature;
  final String? leaseExpiresAt;

  factory EnrollmentResult.fromJson(Map<String, dynamic> json) => EnrollmentResult(
        deviceId: '${json['deviceId'] ?? ''}',
        contractReference: json['contractReference'] as String?,
        imei: json['imei'] as String?,
        leaseKid: '${json['leaseKid'] ?? ''}',
        lease: '${json['lease'] ?? ''}',
        leaseSignature: '${json['leaseSignature'] ?? ''}',
        leaseExpiresAt: json['leaseExpiresAt'] as String?,
      );
}

/// Response to `POST /device/payments/initiate`.
class PaymentInitiation {
  const PaymentInitiation({
    this.paymentId,
    this.reference,
    this.status,
    this.browserUrl,
    this.pollUrl,
    this.instructions,
  });

  final String? paymentId;
  final String? reference;
  final String? status;
  final String? browserUrl;
  final String? pollUrl;
  final String? instructions;

  factory PaymentInitiation.fromJson(Map<String, dynamic> json) => PaymentInitiation(
        paymentId: json['paymentId'] as String?,
        reference: json['reference'] as String?,
        status: json['status'] as String?,
        browserUrl: json['browserUrl'] as String?,
        pollUrl: json['pollUrl'] as String?,
        instructions: json['instructions'] as String?,
      );
}

/// Device event types accepted by `POST /device/events`.
class DeviceEventType {
  DeviceEventType._();

  static const String clockTamper = 'CLOCK_TAMPER';
  static const String simChanged = 'SIM_CHANGED';
  static const String debugEnabled = 'DEBUG_ENABLED';
  static const String adminRemovedAttempt = 'ADMIN_REMOVED_ATTEMPT';
  static const String offlineSelfLock = 'OFFLINE_SELF_LOCK';
  static const String lowBattery = 'LOW_BATTERY';

  static const List<String> all = <String>[
    clockTamper,
    simChanged,
    debugEnabled,
    adminRemovedAttempt,
    offlineSelfLock,
    lowBattery,
  ];
}
