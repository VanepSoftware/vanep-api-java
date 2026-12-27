package br.com.vanep.driver.dto;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.user.dto.UserMeResponseDTO;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

public record DriverMeSummaryResponseDTO(
    String token,
    String displayName,
    @Nullable String photo,
    @Nullable BigDecimal rating,
    long ratingCount,
    DriverApprovalStatus approvalStatus,
    boolean available,
    boolean active,
    Integer experienceYears,
    UserMeResponseDTO user) {}
