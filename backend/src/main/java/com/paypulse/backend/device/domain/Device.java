package com.paypulse.backend.device.domain;

import com.paypulse.backend.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Financed device managed through the Android DPC agent.
 */
@Entity
@Table(name = "devices")
public class Device extends BaseEntity {

    @Column(name = "imei_1", nullable = false, unique = true)
    private String imei1;

    @Column(name = "imei_2")
    private String imei2;

    @Column(name = "serial_number", nullable = false, unique = true)
    private String serialNumber;

    @Column(name = "hardware_id")
    private String hardwareId;

    @Column(name = "device_model")
    private String deviceModel;

    @Column(name = "manufacturer")
    private String manufacturer;

    @Column(name = "fcm_token")
    private String fcmToken;

    @Column(name = "dpc_version")
    private String dpcVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "lock_status", nullable = false)
    private LockStatus lockStatus;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "device_latitude", precision = 9, scale = 6)
    private BigDecimal deviceLatitude;

    @Column(name = "device_longitude", precision = 9, scale = 6)
    private BigDecimal deviceLongitude;

    @Column(name = "device_public_key")
    private String devicePublicKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attestation_summary")
    private String attestationSummary;

    @Column(name = "temporary_unlock_until")
    private Instant temporaryUnlockUntil;

    @Column(name = "lock_reason")
    private String lockReason;

    @Column(name = "battery_level")
    private Integer batteryLevel;

    @Column(name = "os_version")
    private String osVersion;

    @Column(name = "sim_iccid_hash")
    private String simIccidHash;

    @Column(name = "consent_location", nullable = false)
    private boolean consentLocation = false;

    public Device() {
    }

    public String getImei1() {
        return imei1;
    }

    public void setImei1(String imei1) {
        this.imei1 = imei1;
    }

    public String getImei2() {
        return imei2;
    }

    public void setImei2(String imei2) {
        this.imei2 = imei2;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public String getHardwareId() {
        return hardwareId;
    }

    public void setHardwareId(String hardwareId) {
        this.hardwareId = hardwareId;
    }

    public String getDeviceModel() {
        return deviceModel;
    }

    public void setDeviceModel(String deviceModel) {
        this.deviceModel = deviceModel;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer;
    }

    public String getFcmToken() {
        return fcmToken;
    }

    public void setFcmToken(String fcmToken) {
        this.fcmToken = fcmToken;
    }

    public String getDpcVersion() {
        return dpcVersion;
    }

    public void setDpcVersion(String dpcVersion) {
        this.dpcVersion = dpcVersion;
    }

    public LockStatus getLockStatus() {
        return lockStatus;
    }

    public void setLockStatus(LockStatus lockStatus) {
        this.lockStatus = lockStatus;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public void setLastHeartbeatAt(Instant lastHeartbeatAt) {
        this.lastHeartbeatAt = lastHeartbeatAt;
    }

    public BigDecimal getDeviceLatitude() {
        return deviceLatitude;
    }

    public void setDeviceLatitude(BigDecimal deviceLatitude) {
        this.deviceLatitude = deviceLatitude;
    }

    public BigDecimal getDeviceLongitude() {
        return deviceLongitude;
    }

    public void setDeviceLongitude(BigDecimal deviceLongitude) {
        this.deviceLongitude = deviceLongitude;
    }

    public String getDevicePublicKey() {
        return devicePublicKey;
    }

    public void setDevicePublicKey(String devicePublicKey) {
        this.devicePublicKey = devicePublicKey;
    }

    public String getAttestationSummary() {
        return attestationSummary;
    }

    public void setAttestationSummary(String attestationSummary) {
        this.attestationSummary = attestationSummary;
    }

    public Instant getTemporaryUnlockUntil() {
        return temporaryUnlockUntil;
    }

    public void setTemporaryUnlockUntil(Instant temporaryUnlockUntil) {
        this.temporaryUnlockUntil = temporaryUnlockUntil;
    }

    public String getLockReason() {
        return lockReason;
    }

    public void setLockReason(String lockReason) {
        this.lockReason = lockReason;
    }

    public Integer getBatteryLevel() {
        return batteryLevel;
    }

    public void setBatteryLevel(Integer batteryLevel) {
        this.batteryLevel = batteryLevel;
    }

    public String getOsVersion() {
        return osVersion;
    }

    public void setOsVersion(String osVersion) {
        this.osVersion = osVersion;
    }

    public String getSimIccidHash() {
        return simIccidHash;
    }

    public void setSimIccidHash(String simIccidHash) {
        this.simIccidHash = simIccidHash;
    }

    public boolean isConsentLocation() {
        return consentLocation;
    }

    public void setConsentLocation(boolean consentLocation) {
        this.consentLocation = consentLocation;
    }
}
