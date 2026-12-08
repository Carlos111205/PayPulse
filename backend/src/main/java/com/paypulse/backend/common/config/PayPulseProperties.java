package com.paypulse.backend.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Typed binding of the {@code paypulse.*} configuration tree declared in
 * {@code application.yml}. Kebab-case keys map to the camelCase record
 * components (e.g. {@code lease-valid-days} → {@code leaseValidDays}).
 */
@ConfigurationProperties(prefix = "paypulse")
public record PayPulseProperties(
        @DefaultValue("http://localhost:8080") String baseUrl,
        @DefaultValue Jwt jwt,
        @DefaultValue Signing signing,
        @DefaultValue Crypto crypto,
        @DefaultValue Policy policy,
        @DefaultValue Devices devices,
        @DefaultValue Paynow paynow,
        @DefaultValue Sms sms,
        @DefaultValue Firebase firebase,
        @DefaultValue Storage storage,
        @DefaultValue Security security) {

    public record Jwt(
            @DefaultValue("paypulse") String issuer,
            @DefaultValue("900") long accessTtlSeconds,
            @DefaultValue("1209600") long refreshTtlSeconds,
            @DefaultValue("") String signingKeyBase64,
            @DefaultValue("3600") long deviceTtlSeconds) {
    }

    public record Signing(
            @DefaultValue("config/keys/server-signing.pem") String privateKeyPath,
            @DefaultValue("pp-2026-01") String kid,
            @DefaultValue("config/keys/server-signing-pub.pem") String publicKeysPath) {
    }

    public record Crypto(
            @DefaultValue("") String piiKekBase64,
            @DefaultValue("") String blindIndexKeyBase64) {
    }

    public record Policy(
            @DefaultValue("15") int heartbeatIntervalMinutes,
            @DefaultValue("7") int leaseValidDays,
            @DefaultValue("5") int maxOfflineDays,
            @DefaultValue("24") int defaultGraceHours,
            @DefaultValue("2") int maxGraceExtensions,
            @DefaultValue("false") boolean lockOnSimChange,
            @DefaultValue("*151#") String ussdEcocash,
            @DefaultValue("*569#") String ussdInnbucks,
            @DefaultValue("+263242000000") String supportPhone) {
    }

    public record Devices(
            @DefaultValue("http://localhost:9000/paypulse-apk/paypulse-dpc.apk") String apkUrl,
            @DefaultValue("") String apkSignatureChecksum,
            @DefaultValue("com.paypulse.dpc/com.paypulse.dpc.receiver.PayPulseDeviceAdminReceiver") String adminComponent,
            @DefaultValue("30") int enrollmentTtlMinutes) {
    }

    public record Paynow(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("true") boolean useMock,
            @DefaultValue("https://www.paynow.co.zw") String baseUrl,
            @DefaultValue("https://www.paynow.co.zw/interface/initiatetransaction") String initiateUrl,
            @DefaultValue("http://localhost:8090") String mockBaseUrl,
            @DefaultValue("") String integrationId,
            @DefaultValue("") String integrationKey) {
    }

    public record Sms(
            @DefaultValue("logging") String provider,
            @DefaultValue("") String apiUrl,
            @DefaultValue("") String apiKey,
            @DefaultValue("PayPulse") String senderId) {
    }

    public record Firebase(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("config/firebase/service-account.json") String serviceAccountPath,
            @DefaultValue("") String projectId) {
    }

    public record Storage(
            @DefaultValue("http://localhost:9000") String endpoint,
            @DefaultValue("us-east-1") String region,
            @DefaultValue("minioadmin") String accessKey,
            @DefaultValue("minioadmin") String secretKey,
            @DefaultValue("paypulse-kyc") String bucketKyc,
            @DefaultValue("paypulse-apk") String bucketApk,
            @DefaultValue("true") boolean pathStyle) {
    }

    public record Security(
            @DefaultValue("http://localhost:3000") List<String> allowedOrigins) {
    }
}
