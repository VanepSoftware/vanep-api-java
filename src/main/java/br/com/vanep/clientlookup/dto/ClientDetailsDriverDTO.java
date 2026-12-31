package br.com.vanep.clientlookup.dto;

import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record ClientDetailsDriverDTO(
    String driverToken,
    String driverName,
    RelationshipStatus status,
    LinkOrigin origin,
    @Nullable Instant blockedAt,
    Instant createdAt) {}
