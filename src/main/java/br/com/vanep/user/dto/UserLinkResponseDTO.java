package br.com.vanep.user.dto;

import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.user.enums.UserType;

public record UserLinkResponseDTO(
    String token, String name, UserType type, RelationshipStatus status) {}
