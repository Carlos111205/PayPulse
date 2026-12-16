package com.paypulse.backend.customer.domain;

import com.paypulse.backend.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Loan customer / device end-user. The national ID is stored as AES-GCM
 * ciphertext with a deterministic HMAC blind index for lookups.
 */
@Entity
@Table(name = "customers")
public class Customer extends BaseEntity {

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "national_id_number", nullable = false)
    private String nationalIdNumber;

    @Column(name = "national_id_blind_index", nullable = false, unique = true)
    private String nationalIdBlindIndex;

    @Column(name = "phone_number", nullable = false)
    private String phoneNumber;

    @Column(name = "alt_phone_number")
    private String altPhoneNumber;

    @Column(name = "residential_address")
    private String residentialAddress;

    @Column(name = "guarantor_name")
    private String guarantorName;

    @Column(name = "guarantor_phone")
    private String guarantorPhone;

    @Column(name = "id_document_url")
    private String idDocumentUrl;

    @Column(name = "id_document_data")
    private byte[] idDocumentData;

    @Column(name = "id_document_content_type")
    private String idDocumentContentType;

    @Column(name = "id_document_filename")
    private String idDocumentFilename;

    @Column(name = "id_document_sha256")
    private String idDocumentSha256;

    @Column(name = "id_document_uploaded_at")
    private Instant idDocumentUploadedAt;

    @Column(name = "id_document_uploaded_by")
    private UUID idDocumentUploadedBy;

    @Column(name = "selfie_url")
    private String selfieUrl;

    public Customer() {
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getNationalIdNumber() {
        return nationalIdNumber;
    }

    public void setNationalIdNumber(String nationalIdNumber) {
        this.nationalIdNumber = nationalIdNumber;
    }

    public String getNationalIdBlindIndex() {
        return nationalIdBlindIndex;
    }

    public void setNationalIdBlindIndex(String nationalIdBlindIndex) {
        this.nationalIdBlindIndex = nationalIdBlindIndex;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getAltPhoneNumber() {
        return altPhoneNumber;
    }

    public void setAltPhoneNumber(String altPhoneNumber) {
        this.altPhoneNumber = altPhoneNumber;
    }

    public String getResidentialAddress() {
        return residentialAddress;
    }

    public void setResidentialAddress(String residentialAddress) {
        this.residentialAddress = residentialAddress;
    }

    public String getGuarantorName() {
        return guarantorName;
    }

    public void setGuarantorName(String guarantorName) {
        this.guarantorName = guarantorName;
    }

    public String getGuarantorPhone() {
        return guarantorPhone;
    }

    public void setGuarantorPhone(String guarantorPhone) {
        this.guarantorPhone = guarantorPhone;
    }

    public String getIdDocumentUrl() {
        return idDocumentUrl;
    }

    public void setIdDocumentUrl(String idDocumentUrl) {
        this.idDocumentUrl = idDocumentUrl;
    }

    public byte[] getIdDocumentData() {
        return idDocumentData;
    }

    public void setIdDocumentData(byte[] idDocumentData) {
        this.idDocumentData = idDocumentData;
    }

    public String getIdDocumentContentType() {
        return idDocumentContentType;
    }

    public void setIdDocumentContentType(String idDocumentContentType) {
        this.idDocumentContentType = idDocumentContentType;
    }

    public String getIdDocumentFilename() {
        return idDocumentFilename;
    }

    public void setIdDocumentFilename(String idDocumentFilename) {
        this.idDocumentFilename = idDocumentFilename;
    }

    public String getIdDocumentSha256() {
        return idDocumentSha256;
    }

    public void setIdDocumentSha256(String idDocumentSha256) {
        this.idDocumentSha256 = idDocumentSha256;
    }

    public Instant getIdDocumentUploadedAt() {
        return idDocumentUploadedAt;
    }

    public void setIdDocumentUploadedAt(Instant idDocumentUploadedAt) {
        this.idDocumentUploadedAt = idDocumentUploadedAt;
    }

    public UUID getIdDocumentUploadedBy() {
        return idDocumentUploadedBy;
    }

    public void setIdDocumentUploadedBy(UUID idDocumentUploadedBy) {
        this.idDocumentUploadedBy = idDocumentUploadedBy;
    }

    public String getSelfieUrl() {
        return selfieUrl;
    }

    public void setSelfieUrl(String selfieUrl) {
        this.selfieUrl = selfieUrl;
    }
}
