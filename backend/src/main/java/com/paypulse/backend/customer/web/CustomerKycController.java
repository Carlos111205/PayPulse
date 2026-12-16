package com.paypulse.backend.customer.web;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.customer.service.CustomerKycService;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Staff (Admin &amp; Field Agent) KYC document upload and fraud-traceability endpoints.
 */
@RestController
@RequestMapping("/api/v1/agent/customers")
public class CustomerKycController {

    private final CustomerKycService kycService;

    public CustomerKycController(CustomerKycService kycService) {
        this.kycService = kycService;
    }

    public record UploadDocumentRequest(
            @NotBlank String fileName,
            String contentType,
            @NotBlank String base64Data) {
    }

    @PostMapping(value = "/{customerId}/id-document", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CustomerKycService.KycDocumentSummary uploadBase64(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody UploadDocumentRequest request) {
        return kycService.uploadIdDocumentBase64(
                customerId,
                request.fileName(),
                request.contentType(),
                request.base64Data(),
                principal.id(),
                principal.role());
    }

    @PostMapping(value = "/{customerId}/id-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CustomerKycService.KycDocumentSummary uploadMultipart(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable UUID customerId,
            @RequestParam("file") MultipartFile file) {
        try {
            return kycService.uploadIdDocument(
                    customerId,
                    file.getOriginalFilename(),
                    file.getContentType(),
                    file.getBytes(),
                    principal.id(),
                    principal.role());
        } catch (IOException e) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Could not read uploaded National ID file");
        }
    }

    @GetMapping("/{customerId}/id-document")
    public ResponseEntity<byte[]> download(@PathVariable UUID customerId) {
        CustomerKycService.DocumentPayload doc = kycService.getIdDocument(customerId);
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(doc.contentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(doc.fileName()).build().toString())
                .body(doc.data());
    }

    @GetMapping("/{customerId}/kyc")
    public CustomerKycService.CustomerTraceView kyc(@PathVariable UUID customerId) {
        return kycService.getCustomerTrace(customerId);
    }

    @GetMapping("/trace")
    public List<CustomerKycService.CustomerTraceView> trace(@RequestParam("q") String q) {
        return kycService.traceCustomers(q);
    }
}
