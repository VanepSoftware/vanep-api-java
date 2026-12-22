package br.com.vanep.assistant.service;

import br.com.vanep.assistant.dto.AssistantInviteCreateRequestDTO;
import br.com.vanep.assistant.dto.AssistantInviteResponseDTO;
import br.com.vanep.assistant.dto.AssistantPendingInviteDTO;
import br.com.vanep.assistant.enums.AssistantInviteStatus;
import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.mapper.AssistantMapper;
import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.auth.mail.MailService;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.user.service.UserService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AssistantInviteService {

  private static final Logger log = LoggerFactory.getLogger(AssistantInviteService.class);

  private static final Duration REJECTION_COOLDOWN = Duration.ofDays(7);

  private final AssistantInviteRepository inviteRepository;
  private final AssistantRepository assistantRepository;
  private final DriverRepository driverRepository;
  private final UserRepository userRepository;
  private final UserService userService;
  private final MailService mail;
  private final AssistantMapper mapper;
  private final MessageSource messages;
  private final Deeplinks deeplinks;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final Duration inviteTtl;

  public AssistantInviteService(
      AssistantInviteRepository inviteRepository,
      AssistantRepository assistantRepository,
      DriverRepository driverRepository,
      UserRepository userRepository,
      UserService userService,
      MailService mail,
      AssistantMapper mapper,
      MessageSource messages,
      Deeplinks deeplinks,
      TransactionTemplate transactions,
      Clock clock,
      @Value("${vanep.mail.assistant-invite-ttl-hours:72}") long inviteTtlHours) {
    this.inviteRepository = inviteRepository;
    this.assistantRepository = assistantRepository;
    this.driverRepository = driverRepository;
    this.userRepository = userRepository;
    this.userService = userService;
    this.mail = mail;
    this.mapper = mapper;
    this.messages = messages;
    this.deeplinks = deeplinks;
    this.transactions = transactions;
    this.clock = clock;
    this.inviteTtl = Duration.ofHours(inviteTtlHours);
  }

  private String message(String key) {
    return messages.getMessage(key, null, LocaleContextHolder.getLocale());
  }

  @Transactional
  public AssistantInviteResponseDTO createInvite(
      String callerUid, AssistantInviteCreateRequestDTO request) {
    DriverModel driver = resolveDriver(callerUid);
    UserModel user =
        userRepository
            .findByEmail(request.email())
            .orElseThrow(() -> ApiProblemException.notFound("assistant.invite.email_not_found"));

    if (user.getType() != UserType.ASSISTANT) {
      throw ApiProblemException.conflict("assistant.invite.wrong_user_type");
    }

    AssistantModel assistant =
        assistantRepository
            .lockByUserId(user.getId())
            .orElseThrow(() -> ApiProblemException.notFound("assistant.invite.email_not_found"));

    inviteRepository
        .findByAssistantIdAndStatus(assistant.getId(), AssistantInviteStatus.PENDING)
        .filter(pending -> pending.isOverdue(clock.instant()))
        .ifPresent(this::expireBeforeInvitingAgain);

    if (isWithinRejectionCooldown(driver.getId(), assistant.getId())) {
      throw ApiProblemException.conflict("assistant.invite.cooldown");
    }

    if (assistant.getStatus() == AssistantStatus.ACTIVE
        || assistant.getStatus() == AssistantStatus.INACTIVE) {
      throw ApiProblemException.conflict("assistant.invite.not_unlinked");
    }

    if (assistant.getStatus() == AssistantStatus.PENDING) {
      Optional<AssistantInviteModel> pending =
          inviteRepository.findByAssistantIdAndStatus(
              assistant.getId(), AssistantInviteStatus.PENDING);
      if (pending.isPresent()) {
        AssistantInviteModel existing = pending.get();
        if (!existing.getDriver().getId().equals(driver.getId())) {
          throw ApiProblemException.conflict("assistant.invite.not_unlinked");
        }
        cancelPendingInvite(existing, false);
      }
    }

    AssistantInviteModel invite = new AssistantInviteModel();
    invite.setDriver(driver);
    invite.setAssistant(assistant);
    invite.setExpiresAt(clock.instant().plus(inviteTtl));
    invite = inviteRepository.save(invite);

    assistant.setStatus(AssistantStatus.PENDING);
    assistantRepository.save(assistant);

    sendInviteEmail(assistant, driver);

    return mapper.toInviteResponse(invite);
  }

  @Transactional
  public void cancelInvite(String callerUid, String inviteToken) {
    DriverModel driver = resolveDriver(callerUid);
    AssistantInviteModel invite =
        inviteRepository
            .findByToken(inviteToken)
            .orElseThrow(() -> ApiProblemException.notFound("assistant.invite.not_found"));

    if (!invite.getDriver().getId().equals(driver.getId())) {
      throw ApiProblemException.forbidden("assistant.invite.forbidden");
    }

    if (invite.getStatus() != AssistantInviteStatus.PENDING || invite.isOverdue(clock.instant())) {
      throw ApiProblemException.conflict("assistant.invite.not_pending");
    }

    cancelPendingInvite(invite, true);
  }

  @Transactional(readOnly = true)
  public AssistantPendingInviteDTO getPendingInvite(String callerUid) {
    AssistantModel assistant = resolveAssistant(callerUid);
    return mapper.toPendingInvite(requireActionablePendingInvite(assistant));
  }

  @Transactional
  public void acceptPendingInvite(String callerUid) {
    AssistantModel assistant = resolveAssistant(callerUid);
    AssistantInviteModel invite = requireActionablePendingInvite(assistant);

    assistant.setStatus(AssistantStatus.ACTIVE);
    assistant.setDriver(invite.getDriver());
    assistant.setActivatedAt(clock.instant());
    assistantRepository.save(assistant);

    invite.setStatus(AssistantInviteStatus.ACCEPTED);
    invite.setRespondedAt(clock.instant());
    inviteRepository.save(invite);
  }

  @Transactional
  public void rejectPendingInvite(String callerUid) {
    AssistantModel assistant = resolveAssistant(callerUid);
    AssistantInviteModel invite = requireActionablePendingInvite(assistant);

    invite.setStatus(AssistantInviteStatus.REJECTED);
    invite.setRespondedAt(clock.instant());
    inviteRepository.save(invite);

    unlinkIfPending(assistant);
  }

  public int expireOverdue(Instant now, int limit) {
    int expired = 0;
    for (Long id : inviteRepository.findOverduePendingIds(now, Limit.of(limit))) {
      if (expire(id, now)) {
        expired++;
      }
    }
    return expired;
  }

  // A failing row is logged and retried next round, so it never holds back the rows behind it.
  private boolean expire(Long id, Instant now) {
    try {
      return Boolean.TRUE.equals(
          transactions.execute(
              status -> {
                assistantRepository.lockByInviteId(id);
                if (inviteRepository.expire(id, now) == 0) {
                  return false;
                }
                assistantRepository.unlinkPendingByInviteId(id);
                return true;
              }));
    } catch (RuntimeException unexpected) {
      log.warn("Assistant invite {} failed to expire; retried next round.", id, unexpected);
      return false;
    }
  }

  private void expireBeforeInvitingAgain(AssistantInviteModel overdue) {
    overdue.setStatus(AssistantInviteStatus.EXPIRED);
    overdue.setRespondedAt(clock.instant());
    inviteRepository.save(overdue);
    unlinkIfPending(overdue.getAssistant());
  }

  // Never writes: the error would roll the expiry back, so closing the invite is up to the sweep.
  private AssistantInviteModel requireActionablePendingInvite(AssistantModel assistant) {
    if (assistant.getStatus() != AssistantStatus.PENDING) {
      throw lastInviteExpired(assistant)
          ? inviteExpired()
          : ApiProblemException.notFound("assistant.invite.not_found");
    }

    AssistantInviteModel invite =
        inviteRepository
            .findByAssistantIdAndStatus(assistant.getId(), AssistantInviteStatus.PENDING)
            .orElseThrow(() -> ApiProblemException.notFound("assistant.invite.not_found"));

    if (invite.isOverdue(clock.instant())) {
      throw inviteExpired();
    }

    return invite;
  }

  private boolean lastInviteExpired(AssistantModel assistant) {
    return inviteRepository.findStatusesNewestFirst(assistant.getId(), Limit.of(1)).stream()
        .anyMatch(AssistantInviteStatus.EXPIRED::equals);
  }

  private static ApiProblemException inviteExpired() {
    return ApiProblemException.of(HttpStatus.GONE, "assistant.invite.expired");
  }

  private boolean isWithinRejectionCooldown(Long driverId, Long assistantId) {
    Instant since = clock.instant().minus(REJECTION_COOLDOWN);
    return inviteRepository.existsByDriverIdAndAssistantIdAndStatusAndRespondedAtGreaterThanEqual(
        driverId, assistantId, AssistantInviteStatus.REJECTED, since);
  }

  private void cancelPendingInvite(AssistantInviteModel invite, boolean revertAssistant) {
    invite.setStatus(AssistantInviteStatus.CANCELLED);
    invite.setRespondedAt(clock.instant());
    inviteRepository.save(invite);
    if (revertAssistant) {
      unlinkIfPending(invite.getAssistant());
    }
  }

  private void unlinkIfPending(AssistantModel assistant) {
    if (assistant.getStatus() == AssistantStatus.PENDING) {
      assistant.setStatus(AssistantStatus.UNLINKED);
      assistantRepository.save(assistant);
    }
  }

  private void sendInviteEmail(AssistantModel assistant, DriverModel driver) {
    mail.send(
        assistant.getUser().getEmail(),
        message("assistant.invite.email.subject"),
        "email/assistant-invite",
        Map.of(
            "name",
            assistant.getUser().getName(),
            "driverName",
            driver.getUser().getName(),
            "expiryHours",
            String.valueOf(inviteTtl.toHours()),
            Deeplinks.DATA_KEY,
            deeplinks.assistantInvite()));
  }

  private AssistantModel resolveAssistant(String callerUid) {
    UserModel user = userService.requireByTokenAndType(callerUid, UserType.ASSISTANT);
    return assistantRepository
        .findByUserId(user.getId())
        .orElseThrow(() -> ApiProblemException.notFound("assistant.profile.not_found"));
  }

  private DriverModel resolveDriver(String callerUid) {
    UserModel user = userService.requireByToken(callerUid);
    return driverRepository
        .findByUserId(user.getId())
        .orElseThrow(() -> ApiProblemException.notFound("user.driver_profile.not_found"));
  }
}
