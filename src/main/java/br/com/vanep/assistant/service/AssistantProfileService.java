package br.com.vanep.assistant.service;

import br.com.vanep.assistant.dto.AssistantMeSummaryResponseDTO;
import br.com.vanep.assistant.enums.AssistantInviteStatus;
import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.mapper.AssistantMapper;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.time.Clock;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssistantProfileService {

  private final AssistantRepository assistantRepository;
  private final AssistantInviteRepository inviteRepository;
  private final UserService userService;
  private final AssistantMapper mapper;
  private final Clock clock;

  public AssistantProfileService(
      AssistantRepository assistantRepository,
      AssistantInviteRepository inviteRepository,
      UserService userService,
      AssistantMapper mapper,
      Clock clock) {
    this.assistantRepository = assistantRepository;
    this.inviteRepository = inviteRepository;
    this.userService = userService;
    this.mapper = mapper;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public AssistantMeSummaryResponseDTO getProfile(String callerUid) {
    UserModel user = userService.requireByTokenAndType(callerUid, UserType.ASSISTANT);
    AssistantModel assistant = requireByUserId(user.getId());
    return mapper.toMeSummary(
        assistant,
        userService.toMeResponse(user),
        resolvePendingInvite(assistant),
        countFormerLinks(assistant));
  }

  private long countFormerLinks(AssistantModel assistant) {
    Long currentDriverId = assistant.getDriver() == null ? -1L : assistant.getDriver().getId();
    return inviteRepository.countFormerDrivers(assistant.getId(), currentDriverId);
  }

  private AssistantModel requireByUserId(Long userId) {
    return assistantRepository
        .findByUserId(userId)
        .orElseThrow(() -> ApiProblemException.notFound("assistant.profile.not_found"));
  }

  private br.com.vanep.assistant.dto.@Nullable AssistantPendingInviteDTO resolvePendingInvite(
      AssistantModel assistant) {
    if (assistant.getStatus() != AssistantStatus.PENDING) {
      return null;
    }
    return inviteRepository
        .findByAssistantIdAndStatus(assistant.getId(), AssistantInviteStatus.PENDING)
        .filter(invite -> !invite.isOverdue(clock.instant()))
        .map(mapper::toPendingInvite)
        .orElse(null);
  }
}
