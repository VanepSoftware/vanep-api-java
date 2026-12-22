package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record ContractDocumentResponseDTO(
    ContractDocumentStatus status,
    ContractTemplateType templateType,
    Integer templateVersion,
    @Nullable String pdfSha256,
    Instant generatedAt,
    @Nullable Instant failedAt,
    @Nullable ContractDocumentFailureCode failureCode) {}
