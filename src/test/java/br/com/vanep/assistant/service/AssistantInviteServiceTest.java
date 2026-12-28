package br.com.vanep.assistant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.assistant.dto.AssistantInviteCreateRequestDTO;
import br.com.vanep.assistant.dto.AssistantInviteResponseDTO;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class AssistantInviteServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");

  @Mock private AssistantInviteRepository inviteRepository;
  @Mock private AssistantRepository assistantRepository;
  @Mock private DriverRepository driverRepository;
  @Mock private UserRepository userRepository;
  @Mock private UserService userService;
  @Mock private MailService mail;
  @Mock private AssistantMapper mapper;
  @Mock private MessageSource messages;
  @Mock private TransactionTemplate transactions;

  private AssistantInviteService service;

  private UserModel driverUser;
  private DriverModel driver;
  private UserModel assistantUser;
  private AssistantModel assistant;

  @BeforeEach
  void setUp() {
    service =
        new AssistantInviteService(
            inviteRepository,
            assistantRepository,
            driverRepository,
            userRepository,
            userService,
            mail,
            mapper,
            messages,
            new Deeplinks("https://www.vanep.com.br"),
            transactions,
            Clock.fixed(NOW, ZoneOffset.UTC),
            72L);
    lenient()
        .when(transactions.execute(any()))
        .thenAnswer(
            invocation -> invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(null));

    lenient()
        .when(messages.getMessage(any(), any(), any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    driverUser = new UserModel();
    driverUser.setId(1L);
    driverUser.setToken("driver-uid-1");
    driverUser.setEmail("driver@vanep.com");
    driverUser.setName("Driver");
    driverUser.setType(UserType.DRIVER);

    driver = new DriverModel();
    driver.setId(10L);
    driver.setUser(driverUser);
    driver.setDisplayName("Trans Vans");

    assistantUser = new UserModel();
    assistantUser.setId(2L);
    assistantUser.setEmail("assistant@vanep.com");
    assistantUser.setName("Assistant");
    assistantUser.setType(UserType.ASSISTANT);

    assistant = new AssistantModel();
    assistant.setId(20L);
    assistant.setUser(assistantUser);
    assistant.setStatus(AssistantStatus.UNLINKED);
  }

  @Test
  void createInviteSendsEmailAndSetsPending() {
    when(userService.requireByToken("driver-uid-1")).thenReturn(driverUser);
    when(driverRepository.findByUserId(1L)).thenReturn(Optional.of(driver));
    when(userRepository.findByEmail("assistant@vanep.com")).thenReturn(Optional.of(assistantUser));
    when(assistantRepository.lockByUserId(2L)).thenReturn(Optional.of(assistant));
    when(inviteRepository.findByAssistantIdAndStatus(20L, AssistantInviteStatus.PENDING))
        .thenReturn(Optional.empty());
    when(inviteRepository.save(any(AssistantInviteModel.class)))
        .thenAnswer(
            invocation -> {
              AssistantInviteModel invite = invocation.getArgument(0);
              invite.setToken("invite-token");
              invite.setCreatedAt(NOW);
              invite.setExpiresAt(NOW.plus(72, ChronoUnit.HOURS));
              return invite;
            });
    when(mapper.toInviteResponse(any()))
        .thenReturn(
            new AssistantInviteResponseDTO(
                "invite-token",
                "assistant@vanep.com",
                AssistantInviteStatus.PENDING,
                NOW.plus(72, ChronoUnit.HOURS),
                NOW));

    service.createInvite(
        "driver-uid-1", new AssistantInviteCreateRequestDTO("assistant@vanep.com"));

    assertThat(assistant.getStatus()).isEqualTo(AssistantStatus.PENDING);
    verify(mail)
        .send(
            eq("assistant@vanep.com"),
            eq("assistant.invite.email.subject"),
            eq("email/assistant-invite"),
            argThat(
                model ->
                    "https://www.vanep.com.br/deeplink/convite-assistente"
                            .equals(model.get(Deeplinks.DATA_KEY))
                        && "Trans Vans".equals(model.get("driverName"))));
  }

  @Test
  void theSweepUnlinksTheAssistantOfEachExpiredInvite() {
    when(inviteRepository.findOverduePendingIds(NOW, Limit.of(200))).thenReturn(List.of(30L, 31L));
    when(inviteRepository.expire(any(), eq(NOW))).thenReturn(1);

    assertThat(service.expireOverdue(NOW, 200)).isEqualTo(2);

    verify(assistantRepository).unlinkPendingByInviteId(30L);
    verify(assistantRepository).unlinkPendingByInviteId(31L);
  }

  @Test
  void theSweepLeavesTheAssistantOfAnInviteAnsweredBeforeItsTurn() {
    when(inviteRepository.findOverduePendingIds(NOW, Limit.of(200))).thenReturn(List.of(30L));
    when(inviteRepository.expire(30L, NOW)).thenReturn(0);

    assertThat(service.expireOverdue(NOW, 200)).isZero();

    verify(assistantRepository, never()).unlinkPendingByInviteId(any());
  }

  @Test
  void anInviteThatFailsInTheSweepDoesNotHoldBackTheNextOne() {
    when(inviteRepository.findOverduePendingIds(NOW, Limit.of(200))).thenReturn(List.of(30L, 31L));
    when(inviteRepository.expire(30L, NOW))
        .thenThrow(new DataIntegrityViolationException("broken row"));
    when(inviteRepository.expire(31L, NOW)).thenReturn(1);

    assertThat(service.expireOverdue(NOW, 200)).isEqualTo(1);

    verify(assistantRepository).unlinkPendingByInviteId(31L);
  }

  @Test
  void createInviteThrowsConflictForWrongUserType() {
    when(userService.requireByToken("driver-uid-1")).thenReturn(driverUser);
    when(driverRepository.findByUserId(1L)).thenReturn(Optional.of(driver));
    assistantUser.setType(UserType.CLIENT);
    when(userRepository.findByEmail("client@vanep.com")).thenReturn(Optional.of(assistantUser));

    assertThatThrownBy(
            () ->
                service.createInvite(
                    "driver-uid-1", new AssistantInviteCreateRequestDTO("client@vanep.com")))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(ex.getCode()).isEqualTo("assistant.invite.wrong_user_type");
            });
  }

  @Test
  void resendCancelsPreviousPendingInviteFromSameDriver() {
    when(userService.requireByToken("driver-uid-1")).thenReturn(driverUser);
    when(driverRepository.findByUserId(1L)).thenReturn(Optional.of(driver));
    when(userRepository.findByEmail("assistant@vanep.com")).thenReturn(Optional.of(assistantUser));
    when(assistantRepository.lockByUserId(2L)).thenReturn(Optional.of(assistant));

    AssistantInviteModel previous = new AssistantInviteModel();
    previous.setDriver(driver);
    previous.setAssistant(assistant);
    previous.setStatus(AssistantInviteStatus.PENDING);
    previous.setExpiresAt(NOW.plus(24, ChronoUnit.HOURS));

    assistant.setStatus(AssistantStatus.PENDING);
    when(inviteRepository.findByAssistantIdAndStatus(20L, AssistantInviteStatus.PENDING))
        .thenReturn(Optional.of(previous));
    when(inviteRepository.save(any(AssistantInviteModel.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.createInvite(
        "driver-uid-1", new AssistantInviteCreateRequestDTO("assistant@vanep.com"));

    ArgumentCaptor<AssistantInviteModel> captor =
        ArgumentCaptor.forClass(AssistantInviteModel.class);
    verify(inviteRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
    assertThat(
            captor.getAllValues().stream()
                .anyMatch(invite -> invite.getStatus() == AssistantInviteStatus.CANCELLED))
        .isTrue();
  }
}
