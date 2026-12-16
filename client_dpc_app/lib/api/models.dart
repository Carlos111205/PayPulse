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

// ---------------------------------------------------------------------------
// Frictionless Client Auth, Dashboard Contract & Unified Payment Models
// ---------------------------------------------------------------------------

/// Normalizes a Zimbabwean mobile number (`077...`, `+263 77...`, `77...`)
/// to strict E.164 (`+263...`), or returns null when invalid.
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

class ClientSession {
  const ClientSession({
    required this.accessToken,
    required this.expiresInSeconds,
    required this.customerId,
    required this.fullName,
    required this.phoneE164,
    required this.contractId,
    required this.deviceId,
    required this.status,
    required this.serverEpochMillis,
  });

  final String accessToken;
  final int expiresInSeconds;
  final String customerId;
  final String fullName;
  final String phoneE164;
  final String contractId;
  final String deviceId;
  final String status;
  final int serverEpochMillis;

  factory ClientSession.fromJson(Map<String, dynamic> json) => ClientSession(
        accessToken: '${json['accessToken'] ?? ''}',
        expiresInSeconds: (json['expiresInSeconds'] as num?)?.toInt() ?? 0,
        customerId: '${json['customerId'] ?? ''}',
        fullName: '${json['fullName'] ?? ''}',
        phoneE164: '${json['phoneE164'] ?? ''}',
        contractId: '${json['contractId'] ?? ''}',
        deviceId: '${json['deviceId'] ?? ''}',
        status: '${json['status'] ?? 'ACTIVE'}',
        serverEpochMillis: (json['serverEpochMillis'] as num?)?.toInt() ??
            DateTime.now().millisecondsSinceEpoch,
      );

  Map<String, dynamic> toJson() => <String, dynamic>{
        'accessToken': accessToken,
        'expiresInSeconds': expiresInSeconds,
        'customerId': customerId,
        'fullName': fullName,
        'phoneE164': phoneE164,
        'contractId': contractId,
        'deviceId': deviceId,
        'status': status,
        'serverEpochMillis': serverEpochMillis,
      };
}

class ClientInstallment {
  const ClientInstallment({
    required this.installmentNumber,
    required this.amount,
    required this.amountPaid,
    required this.status,
    this.dueDate,
  });

  final int installmentNumber;
  final double amount;
  final double amountPaid;
  final String status;
  final DateTime? dueDate;

  factory ClientInstallment.fromJson(Map<String, dynamic> json) =>
      ClientInstallment(
        installmentNumber: (json['installmentNumber'] as num?)?.toInt() ?? 0,
        amount: (json['amount'] as num?)?.toDouble() ?? 0,
        amountPaid: (json['amountPaid'] as num?)?.toDouble() ?? 0,
        status: '${json['status'] ?? 'PENDING'}',
        dueDate: DateTime.tryParse('${json['dueDate'] ?? ''}'),
      );
}

class ClientPaymentRecord {
  const ClientPaymentRecord({
    required this.id,
    required this.amount,
    required this.currency,
    required this.gateway,
    required this.reference,
    required this.status,
    this.receiptNumber,
    this.createdAt,
  });

  final String id;
  final double amount;
  final String currency;
  final String gateway;
  final String reference;
  final String status;
  final String? receiptNumber;
  final DateTime? createdAt;

  factory ClientPaymentRecord.fromJson(Map<String, dynamic> json) =>
      ClientPaymentRecord(
        id: '${json['id'] ?? ''}',
        amount: (json['amount'] as num?)?.toDouble() ?? 0,
        currency: '${json['currency'] ?? 'USD'}',
        gateway: '${json['gateway'] ?? ''}',
        reference: '${json['reference'] ?? ''}',
        status: '${json['status'] ?? ''}',
        receiptNumber: json['receiptNumber'] as String?,
        createdAt: DateTime.tryParse('${json['createdAt'] ?? ''}'),
      );
}

class ClientContract {
  const ClientContract({
    required this.contractId,
    required this.contractReference,
    required this.customerId,
    required this.customerName,
    required this.phoneE164,
    required this.deviceId,
    required this.deviceModel,
    required this.manufacturer,
    required this.imei1,
    required this.currency,
    required this.totalPrice,
    required this.depositPaid,
    required this.financedAmount,
    required this.amountPaid,
    required this.remainingBalance,
    required this.installmentAmount,
    required this.repaymentFrequency,
    required this.totalInstallments,
    required this.paidInstallments,
    required this.remainingWeeks,
    required this.gracePeriodHours,
    required this.status,
    required this.rawStatus,
    required this.lockStatus,
    required this.uninstallAllowed,
    required this.serverEpochMillis,
    this.nextDueDate,
    this.overdueAt,
    this.installments = const <ClientInstallment>[],
    this.payments = const <ClientPaymentRecord>[],
  });

  final String contractId;
  final String contractReference;
  final String customerId;
  final String customerName;
  final String phoneE164;
  final String deviceId;
  final String deviceModel;
  final String manufacturer;
  final String imei1;
  final String currency;
  final double totalPrice;
  final double depositPaid;
  final double financedAmount;
  final double amountPaid;
  final double remainingBalance;
  final double installmentAmount;
  final String repaymentFrequency;
  final int totalInstallments;
  final int paidInstallments;
  final int remainingWeeks;
  final DateTime? nextDueDate;
  final DateTime? overdueAt;
  final int gracePeriodHours;
  final String status; // ACTIVE | OVERDUE | COMPLETED
  final String rawStatus;
  final String lockStatus;
  final bool uninstallAllowed;
  final int serverEpochMillis;
  final List<ClientInstallment> installments;
  final List<ClientPaymentRecord> payments;

  bool get isCompleted =>
      status.toUpperCase() == 'COMPLETED' ||
      (remainingBalance <= 0 && remainingWeeks == 0);

  bool get isOverdue => status.toUpperCase() == 'OVERDUE' && !isCompleted;

  double get progressRatio {
    if (totalPrice <= 0) return isCompleted ? 1.0 : 0.0;
    return (amountPaid / totalPrice).clamp(0.0, 1.0);
  }

  factory ClientContract.fromJson(Map<String, dynamic> json) => ClientContract(
        contractId: '${json['contractId'] ?? ''}',
        contractReference: '${json['contractReference'] ?? ''}',
        customerId: '${json['customerId'] ?? ''}',
        customerName: '${json['customerName'] ?? ''}',
        phoneE164: '${json['phoneE164'] ?? ''}',
        deviceId: '${json['deviceId'] ?? ''}',
        deviceModel: '${json['deviceModel'] ?? ''}',
        manufacturer: '${json['manufacturer'] ?? ''}',
        imei1: '${json['imei1'] ?? ''}',
        currency: '${json['currency'] ?? 'USD'}',
        totalPrice: (json['totalPrice'] as num?)?.toDouble() ?? 0,
        depositPaid: (json['depositPaid'] as num?)?.toDouble() ?? 0,
        financedAmount: (json['financedAmount'] as num?)?.toDouble() ?? 0,
        amountPaid: (json['amountPaid'] as num?)?.toDouble() ?? 0,
        remainingBalance: (json['remainingBalance'] as num?)?.toDouble() ?? 0,
        installmentAmount:
            (json['installmentAmount'] as num?)?.toDouble() ?? 0,
        repaymentFrequency: '${json['repaymentFrequency'] ?? 'WEEKLY'}',
        totalInstallments: (json['totalInstallments'] as num?)?.toInt() ?? 0,
        paidInstallments: (json['paidInstallments'] as num?)?.toInt() ?? 0,
        remainingWeeks: (json['remainingWeeks'] as num?)?.toInt() ?? 0,
        nextDueDate: DateTime.tryParse('${json['nextDueDate'] ?? ''}'),
        overdueAt: DateTime.tryParse('${json['overdueAt'] ?? ''}'),
        gracePeriodHours: (json['gracePeriodHours'] as num?)?.toInt() ?? 24,
        status: '${json['status'] ?? 'ACTIVE'}',
        rawStatus: '${json['rawStatus'] ?? ''}',
        lockStatus: '${json['lockStatus'] ?? 'ACTIVE'}',
        uninstallAllowed: json['uninstallAllowed'] == true,
        serverEpochMillis: (json['serverEpochMillis'] as num?)?.toInt() ??
            DateTime.now().millisecondsSinceEpoch,
        installments: (json['installments'] as List<dynamic>? ?? const [])
            .map((e) => ClientInstallment.fromJson(e as Map<String, dynamic>))
            .toList(growable: false),
        payments: (json['payments'] as List<dynamic>? ?? const [])
            .map((e) =>
                ClientPaymentRecord.fromJson(e as Map<String, dynamic>))
            .toList(growable: false),
      );

  Map<String, dynamic> toJson() => <String, dynamic>{
        'contractId': contractId,
        'contractReference': contractReference,
        'customerId': customerId,
        'customerName': customerName,
        'phoneE164': phoneE164,
        'deviceId': deviceId,
        'deviceModel': deviceModel,
        'manufacturer': manufacturer,
        'imei1': imei1,
        'currency': currency,
        'totalPrice': totalPrice,
        'depositPaid': depositPaid,
        'financedAmount': financedAmount,
        'amountPaid': amountPaid,
        'remainingBalance': remainingBalance,
        'installmentAmount': installmentAmount,
        'repaymentFrequency': repaymentFrequency,
        'totalInstallments': totalInstallments,
        'paidInstallments': paidInstallments,
        'remainingWeeks': remainingWeeks,
        'nextDueDate': nextDueDate?.toIso8601String(),
        'overdueAt': overdueAt?.toIso8601String(),
        'gracePeriodHours': gracePeriodHours,
        'status': status,
        'rawStatus': rawStatus,
        'lockStatus': lockStatus,
        'uninstallAllowed': uninstallAllowed,
        'serverEpochMillis': serverEpochMillis,
      };
}

class ClientPaymentStatus {
  const ClientPaymentStatus({
    required this.paymentId,
    required this.reference,
    required this.status,
    required this.contractStatus,
    required this.lockStatus,
    required this.principalBalance,
    this.receiptNumber,
  });

  final String paymentId;
  final String reference;
  final String status;
  final String contractStatus;
  final String lockStatus;
  final double principalBalance;
  final String? receiptNumber;

  bool get isPaid => status.toUpperCase() == 'PAID';
  bool get isFailed =>
      status.toUpperCase() == 'FAILED' ||
      status.toUpperCase() == 'CANCELLED' ||
      status.toUpperCase() == 'EXPIRED';

  factory ClientPaymentStatus.fromJson(Map<String, dynamic> json) =>
      ClientPaymentStatus(
        paymentId: '${json['paymentId'] ?? ''}',
        reference: '${json['reference'] ?? ''}',
        status: '${json['status'] ?? 'PENDING'}',
        contractStatus: '${json['contractStatus'] ?? ''}',
        lockStatus: '${json['lockStatus'] ?? ''}',
        principalBalance: (json['principalBalance'] as num?)?.toDouble() ?? 0,
        receiptNumber: json['receiptNumber'] as String?,
      );
}
