package br.com.vanep.driver.dto;

import java.math.BigDecimal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

// A rating as any signed-in user sees it: the author goes by first name and last initial.
public record DriverProfileRatingResponseDTO(
    String authorName, BigDecimal rating, @Nullable String comment, Instant createdAt) {}
