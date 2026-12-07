package br.com.vanep.assistant.mapper;

import br.com.vanep.assistant.dto.AssistantDriverSummaryDTO;
import br.com.vanep.assistant.dto.AssistantInviteResponseDTO;
import br.com.vanep.assistant.dto.AssistantListItemResponseDTO;
import br.com.vanep.assistant.dto.AssistantMeSummaryResponseDTO;
import br.com.vanep.assistant.dto.AssistantPendingInviteDTO;
import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.media.web.MediaUrl;
import br.com.vanep.user.dto.UserMeResponseDTO;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class AssistantMapper {
  public AssistantInviteResponseDTO toInviteResponse(AssistantInviteModel invite) {
    return new AssistantInviteResponseDTO(
        invite.getToken(),
        invite.getAssistant().getUser().getEmail(),
        invite.getStatus(),
        invite.getExpiresAt(),
        invite.getCreatedAt());
  }

  public AssistantListItemResponseDTO toListItem(AssistantModel assistant) {
    return new AssistantListItemResponseDTO(
        assistant.getToken(),
        assistant.getUser().getName(),
        assistant.getUser().getEmail(),
        photoUrl(assistant),
        assistant.getStatus(),
        assistant.getActivatedAt());
  }

  /**
   * An invite the assistant has not answered. The driver only typed an e-mail, so nothing else
   * about the account is shown before the invite is accepted.
   */
  public AssistantListItemResponseDTO toPendingListItem(AssistantInviteModel invite) {
    AssistantModel assistant = invite.getAssistant();
    return new AssistantListItemResponseDTO(
        assistant.getToken(),
        assistant.getUser().getEmail(),
        null,
        null,
        AssistantStatus.PENDING,
        null);
  }

  public AssistantMeSummaryResponseDTO toMeSummary(
      AssistantModel assistant,
      UserMeResponseDTO user,
      @Nullable AssistantPendingInviteDTO pendingInvite,
      long formerLinkCount) {
    return new AssistantMeSummaryResponseDTO(
        assistant.getToken(),
        photoUrl(assistant),
        assistant.getStatus(),
        pendingInvite,
        user,
        formerLinkCount);
  }

  public AssistantPendingInviteDTO toPendingInvite(AssistantInviteModel invite) {
    return new AssistantPendingInviteDTO(
        invite.getToken(), invite.getExpiresAt(), toDriverSummary(invite.getDriver()));
  }

  public AssistantDriverSummaryDTO toDriverSummary(DriverModel driver) {
    return new AssistantDriverSummaryDTO(
        driver.getUser().getName(),
        MediaUrl.of("/api/drivers", driver.getToken(), "photo", driver.getPhoto()),
        driver.getRating());
  }

  private @Nullable String photoUrl(AssistantModel assistant) {
    return MediaUrl.of("/api/assistants", assistant.getToken(), "photo", assistant.getPhoto());
  }
}
