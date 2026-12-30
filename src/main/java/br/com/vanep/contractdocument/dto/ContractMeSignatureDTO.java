package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record ContractMeSignatureDTO(
    SignatureStatus status,
    @Nullable Instant deadlineAt,
    @Nullable ContractCancelReason cancelReason) {}
