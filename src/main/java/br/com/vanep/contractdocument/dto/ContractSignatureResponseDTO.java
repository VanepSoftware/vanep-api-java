package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record ContractSignatureResponseDTO(
    SignatureStatus status,
    boolean sendRequested,
    @Nullable Instant sentAt,
    @Nullable Instant clientSignedAt,
    @Nullable Instant driverSignedAt,
    @Nullable Instant finishedAt,
    @Nullable Instant deadlineAt,
    @Nullable String signedPdfSha256,
    @Nullable SignatureSendFailureCode sendFailureCode,
    @Nullable Instant deliveryFailedAt,
    @Nullable Instant documentMissingAt,
    @Nullable ContractCancelReason cancelReason,
    @Nullable Instant cancelledAt,
    @Nullable ContractRefusalReason refusalReason,
    @Nullable String refusalNote) {}
