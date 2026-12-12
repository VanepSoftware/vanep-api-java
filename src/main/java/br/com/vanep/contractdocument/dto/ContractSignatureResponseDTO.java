package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record ContractSignatureResponseDTO(
    SignatureStatus status,
    @Nullable Instant sentAt,
    @Nullable Instant clientSignedAt,
    @Nullable Instant driverSignedAt,
    @Nullable Instant deadlineAt,
    @Nullable String signedPdfSha256,
    @Nullable SignatureSendFailureCode sendFailureCode,
    @Nullable ContractCancelReason cancelReason,
    @Nullable ContractRefusalReason refusalReason,
    @Nullable String refusalNote) {}
