package com.paypulse.backend.customer.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.admin.service.AuditService;
import com.paypulse.backend.common.crypto.PiiCrypto;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.customer.domain.Customer;
import com.paypulse.backend.customer.repo.CustomerRepository;
import com.paypulse.backend.device.domain.Device;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fraud-prevention KYC document upload and customer traceability queries for
 * admins and field agents.
 */
@Service
public class CustomerKycService {

    public static final int MAX_DOCUMENT_BYTES = 5 * 1024 * 1024;
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "application/pdf");

    private final CustomerRepository customerRepository;
    private final ContractRepository contractRepository;
    private final PiiCrypto piiCrypto;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CustomerKycService(CustomerRepository customerRepository,
                              ContractRepository contractRepository,
                              PiiCrypto piiCrypto,
                              AuditService auditService,
                              ObjectMapper objectMapper,
                              Clock clock) {
        this.customerRepository = customerRepository;
        this.contractRepository = contractRepository;
        this.piiCrypto = piiCrypto;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record KycDocumentSummary(UUID customerId, boolean hasIdDocument, String fileName,
                                     String contentType, long sizeBytes, String sha256,
                                     Instant uploadedAt, UUID uploadedBy) {
    }

    public record DocumentPayload(byte[] data, String contentType, String fileName, String sha256) {
    }

    public record TracedContract(UUID contractId, String contractReference, String status,
                                 String currency, BigDecimal principalBalance,
                                 UUID deviceId, String imei1, String serialNumber,
                                 String deviceModel, String lockStatus,
                                 Instant lastHeartbeatAt, BigDecimal latitude, BigDecimal longitude) {
    }

    public record CustomerTraceView(UUID customerId, String fullName, String nationalIdNumber,
                                    String phoneNumber, String altPhoneNumber,
                                    String residentialAddress, String guarantorName,
                                    String guarantorPhone, KycDocumentSummary idDocument,
                                    List<TracedContract> contracts) {
    }

    @Transactional
    public KycDocumentSummary uploadIdDocumentBase64(UUID customerId, String fileName, String contentType,
                                                     String base64Data, UUID actorId, String actorRole) {
        if (base64Data == null || base64Data.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "National ID file data is required");
        }
        String cleanBase64 = base64Data.trim();
        String detectedType = contentType;
        if (cleanBase64.startsWith("data:") && cleanBase64.contains(",")) {
            int comma = cleanBase64.indexOf(',');
            String meta = cleanBase64.substring(5, comma);
            int semi = meta.indexOf(';');
            if ((detectedType == null || detectedType.isBlank()) && semi > 0) {
                detectedType = meta.substring(0, semi);
            }
            cleanBase64 = cleanBase64.substring(comma + 1);
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(cleanBase64.replaceAll("\\s+", ""));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Invalid base64 document payload");
        }
        return uploadIdDocument(customerId, fileName, detectedType, bytes, actorId, actorRole);
    }

    @Transactional
    public KycDocumentSummary uploadIdDocument(UUID customerId, String fileName, String contentType,
                                               byte[] bytes, UUID actorId, String actorRole) {
        if (bytes == null || bytes.length == 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "National ID document cannot be empty");
        }
        if (bytes.length > MAX_DOCUMENT_BYTES) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "National ID document exceeds 5 MB limit");
        }
        String safeName = sanitizeFilename(fileName);
        String resolvedType = resolveContentType(contentType, safeName);
        String sha256 = sha256Hex(bytes);

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer not found"));
        String prevSha = customer.getIdDocumentSha256();
        Instant now = clock.instant();

        customer.setIdDocumentData(bytes);
        customer.setIdDocumentContentType(resolvedType);
        customer.setIdDocumentFilename(safeName);
        customer.setIdDocumentSha256(sha256);
        customer.setIdDocumentUploadedAt(now);
        customer.setIdDocumentUploadedBy(actorId);
        customer.setIdDocumentUrl("/api/v1/agent/customers/" + customerId + "/id-document");
        customerRepository.save(customer);

        auditService.record(
                actorId,
                actorRole == null ? "STAFF" : actorRole,
                "UPLOAD_NATIONAL_ID",
                "CUSTOMER",
                customerId,
                "National ID uploaded (" + safeName + ")",
                prevSha == null ? null : toJson(Map.of("sha256", prevSha)),
                toJson(Map.of("sha256", sha256, "fileName", safeName, "contentType", resolvedType)));

        return toSummary(customer);
    }

    @Transactional(readOnly = true)
    public DocumentPayload getIdDocument(UUID customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer not found"));
        byte[] data = customer.getIdDocumentData();
        if (data == null || data.length == 0) {
            throw new ApiException(ErrorCode.NOT_FOUND, "No National ID document uploaded for this customer");
        }
        String contentType = customer.getIdDocumentContentType() == null
                ? "application/octet-stream"
                : customer.getIdDocumentContentType();
        String fileName = sanitizeFilename(customer.getIdDocumentFilename());
        return new DocumentPayload(data, contentType, fileName, customer.getIdDocumentSha256());
    }

    @Transactional(readOnly = true)
    public CustomerTraceView getCustomerTrace(UUID customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer not found"));
        return toTraceView(customer, contractRepository.findByCustomerId(customerId));
    }

    @Transactional(readOnly = true)
    public List<CustomerTraceView> traceCustomers(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String trimmed = query.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String blindIndex = safeBlindIndex(trimmed);
        String normalizedPhone = CustomerPortalService.normalizePhone(trimmed);

        Map<UUID, Customer> matched = new LinkedHashMap<>();
        if (blindIndex != null) {
            customerRepository.findByNationalIdBlindIndex(blindIndex)
                    .ifPresent(c -> matched.put(c.getId(), c));
        }

        List<Contract> allContracts = contractRepository.findAllWithCustomerAndDevice();
        for (Contract contract : allContracts) {
            Customer cust = contract.getCustomer();
            Device dev = contract.getDevice();
            boolean hit = (contract.getContractReference() != null
                    && contract.getContractReference().toLowerCase(Locale.ROOT).contains(lower))
                    || (cust.getFullName() != null
                    && cust.getFullName().toLowerCase(Locale.ROOT).contains(lower))
                    || (!normalizedPhone.isEmpty()
                    && (CustomerPortalService.normalizePhone(cust.getPhoneNumber()).contains(normalizedPhone)
                    || CustomerPortalService.normalizePhone(cust.getAltPhoneNumber()).contains(normalizedPhone)))
                    || (dev.getImei1() != null && dev.getImei1().toLowerCase(Locale.ROOT).contains(lower))
                    || (dev.getSerialNumber() != null
                    && dev.getSerialNumber().toLowerCase(Locale.ROOT).contains(lower));
            if (hit) {
                matched.putIfAbsent(cust.getId(), cust);
            }
        }

        return matched.values().stream()
                .limit(25)
                .map(c -> toTraceView(c, contractRepository.findByCustomerId(c.getId())))
                .toList();
    }

    private CustomerTraceView toTraceView(Customer c, List<Contract> contracts) {
        String plainId = safeDecryptNationalId(c.getNationalIdNumber());
        List<TracedContract> tracedContracts = contracts.stream()
                .map(con -> {
                    Device d = con.getDevice();
                    return new TracedContract(
                            con.getId(),
                            con.getContractReference(),
                            con.getStatus().name(),
                            con.getCurrency().isoCode(),
                            con.getPrincipalBalance(),
                            d.getId(),
                            d.getImei1(),
                            d.getSerialNumber(),
                            d.getDeviceModel(),
                            d.getLockStatus() == null ? null : d.getLockStatus().name(),
                            d.getLastHeartbeatAt(),
                            d.getDeviceLatitude(),
                            d.getDeviceLongitude());
                })
                .toList();
        return new CustomerTraceView(
                c.getId(),
                c.getFullName(),
                plainId,
                c.getPhoneNumber(),
                c.getAltPhoneNumber(),
                c.getResidentialAddress(),
                c.getGuarantorName(),
                c.getGuarantorPhone(),
                toSummary(c),
                tracedContracts);
    }

    private KycDocumentSummary toSummary(Customer c) {
        byte[] data = c.getIdDocumentData();
        boolean hasDoc = data != null && data.length > 0;
        return new KycDocumentSummary(
                c.getId(),
                hasDoc,
                c.getIdDocumentFilename(),
                c.getIdDocumentContentType(),
                hasDoc ? data.length : 0L,
                c.getIdDocumentSha256(),
                c.getIdDocumentUploadedAt(),
                c.getIdDocumentUploadedBy());
    }

    public String safeDecryptNationalId(String storedValue) {
        if (storedValue == null || storedValue.isBlank()) {
            return "";
        }
        try {
            return piiCrypto.decrypt(storedValue);
        } catch (RuntimeException ignored) {
            return storedValue;
        }
    }

    private String safeBlindIndex(String raw) {
        try {
            return piiCrypto.blindIndex(NationalIdNormalizer.normalize(raw));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "national-id.jpg";
        }
        String base = raw.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        String clean = base.replaceAll("[^A-Za-z0-9._-]", "_");
        return clean.isBlank() ? "national-id.jpg" : clean;
    }

    private static String resolveContentType(String contentType, String fileName) {
        String normalized = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        int semi = normalized.indexOf(';');
        if (semi > 0) {
            normalized = normalized.substring(0, semi).trim();
        }
        if ("image/jpg".equals(normalized) || "image/pjpeg".equals(normalized)) {
            normalized = "image/jpeg";
        }
        if (ALLOWED_TYPES.contains(normalized)) {
            return normalized;
        }
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lowerName.endsWith(".png")) {
            return "image/png";
        }
        if (lowerName.endsWith(".webp")) {
            return "image/webp";
        }
        if (lowerName.endsWith(".pdf")) {
            return "application/pdf";
        }
        throw new ApiException(ErrorCode.VALIDATION_ERROR,
                "Unsupported document type. Upload JPG, PNG, WEBP, or PDF.");
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize audit JSON", e);
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
