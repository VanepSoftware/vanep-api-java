package br.com.vanep.user.mapper;

import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.user.dto.UserDetailResponseDTO;
import br.com.vanep.user.dto.UserLinkResponseDTO;
import br.com.vanep.user.dto.UserSummaryResponseDTO;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class UserLookupMapper {

  public UserSummaryResponseDTO toSummary(UserModel user) {
    return new UserSummaryResponseDTO(
        user.getToken(),
        user.getName(),
        user.getEmail(),
        user.getType(),
        null,
        user.getCreatedAt());
  }

  public UserDetailResponseDTO toDetail(UserModel user, List<UserLinkResponseDTO> links) {
    return new UserDetailResponseDTO(
        user.getToken(),
        user.getName(),
        user.getEmail(),
        user.getType(),
        null,
        user.getCreatedAt(),
        user.getPhone(),
        user.getDocument(),
        user.getBirthDate(),
        links);
  }

  public UserLinkResponseDTO toLink(UserModel other, RelationshipStatus status) {
    return new UserLinkResponseDTO(other.getToken(), other.getName(), other.getType(), status);
  }

  public RelationshipStatus toRelationshipStatus(AssistantStatus status) {
    return switch (status) {
      case PENDING -> RelationshipStatus.PENDING;
      case ACTIVE -> RelationshipStatus.ACTIVE;
      case INACTIVE, UNLINKED -> RelationshipStatus.INACTIVE;
    };
  }
}
