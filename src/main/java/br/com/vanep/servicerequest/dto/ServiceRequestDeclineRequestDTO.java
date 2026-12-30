package br.com.vanep.servicerequest.dto;

import br.com.vanep.servicerequest.enums.ServiceRequestDeclineReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record ServiceRequestDeclineRequestDTO(
    @NotNull(message = "{service_request.decline.reason.required}")
        ServiceRequestDeclineReason reason,
    @Size(max = 500, message = "{service_request.decline.note.too_long}") @Nullable String note) {}
