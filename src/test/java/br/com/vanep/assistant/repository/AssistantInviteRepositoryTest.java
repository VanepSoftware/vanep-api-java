package br.com.vanep.assistant.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.assistant.enums.AssistantInviteStatus;
import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class AssistantInviteRepositoryTest {

  @Autowired private AssistantInviteRepository inviteRepository;
  @Autowired private AssistantRepository assistantRepository;
  @Autowired private DriverRepository driverRepository;
  @Autowired private UserRepository users;
  @Autowired private TransactionTemplate transactions;

  @Test
  void saveAssignsPublicTokenAndFindsByToken() {
    DriverModel driver = createDriver("driver@vanep.com", "12345678909");
    AssistantModel assistant = createAssistant("assistant@vanep.com", "98765432100");
    AssistantInviteModel invite = buildInvite(driver, assistant);

    AssistantInviteModel saved = inviteRepository.save(invite);

    assertThat(saved.getToken()).isNotBlank().hasSize(25);
    assertThat(saved.getStatus()).isEqualTo(AssistantInviteStatus.PENDING);
    AssistantInviteModel byToken = inviteRepository.findByToken(saved.getToken()).orElseThrow();
    assertThat(byToken.getId()).isEqualTo(saved.getId());
  }

  @Test
  void findsPendingInviteByAssistantId() {
    DriverModel driver = createDriver("driver5@vanep.com", "44455566677");
    AssistantModel assistant = createAssistant("assistant5@vanep.com", "88899900011");
    AssistantInviteModel invite = buildInvite(driver, assistant);
    inviteRepository.save(invite);

    AssistantInviteModel found =
        inviteRepository
            .findByAssistantIdAndStatus(assistant.getId(), AssistantInviteStatus.PENDING)
            .orElseThrow();
    assertThat(found.getToken()).isEqualTo(invite.getToken());
  }

  @Test
  void rejectedCooldownQueryDetectsRecentRejectionForSamePair() {
    DriverModel driver = createDriver("driver2@vanep.com", "11122233344");
    AssistantModel assistant = createAssistant("assistant2@vanep.com", "55566677788");
    Instant threeDaysAgo = Instant.now().minus(3, ChronoUnit.DAYS);

    AssistantInviteModel rejected = buildInvite(driver, assistant);
    rejected.setStatus(AssistantInviteStatus.REJECTED);
    rejected.setRespondedAt(threeDaysAgo);
    inviteRepository.save(rejected);

    Instant sevenDaysAgo = Instant.now().minus(7, ChronoUnit.DAYS);
    assertThat(
            inviteRepository.existsByDriverIdAndAssistantIdAndStatusAndRespondedAtGreaterThanEqual(
                driver.getId(), assistant.getId(), AssistantInviteStatus.REJECTED, sevenDaysAgo))
        .isTrue();
  }

  @Test
  void rejectedCooldownQueryIgnoresRejectionsOlderThanSevenDays() {
    DriverModel driver = createDriver("driver3@vanep.com", "22233344455");
    AssistantModel assistant = createAssistant("assistant3@vanep.com", "66677788899");
    Instant tenDaysAgo = Instant.now().minus(10, ChronoUnit.DAYS);

    AssistantInviteModel rejected = buildInvite(driver, assistant);
    rejected.setStatus(AssistantInviteStatus.REJECTED);
    rejected.setRespondedAt(tenDaysAgo);
    inviteRepository.save(rejected);

    Instant sevenDaysAgo = Instant.now().minus(7, ChronoUnit.DAYS);
    assertThat(
            inviteRepository.existsByDriverIdAndAssistantIdAndStatusAndRespondedAtGreaterThanEqual(
                driver.getId(), assistant.getId(), AssistantInviteStatus.REJECTED, sevenDaysAgo))
        .isFalse();
  }

  @ParameterizedTest
  @EnumSource(
      value = AssistantInviteStatus.class,
      names = {"ACCEPTED", "REJECTED", "CANCELLED"})
  void anAnsweredInviteNeverExpires(AssistantInviteStatus answered) {
    Instant now = Instant.now();
    AssistantInviteModel invite =
        buildInvite(
            createDriver("driver6@vanep.com", "55566677799"),
            createAssistant("assistant6@vanep.com", "99900011133"));
    invite.setStatus(answered);
    invite.setExpiresAt(now.minus(1, ChronoUnit.HOURS));
    Long id = inviteRepository.save(invite).getId();

    int expired =
        Objects.requireNonNull(transactions.execute(status -> inviteRepository.expire(id, now)));

    assertThat(expired).isZero();
    assertThat(inviteRepository.findById(id).orElseThrow().getStatus()).isEqualTo(answered);
  }

  @Test
  void softDeletedInviteIsAbsentFromDefaultQueries() {
    DriverModel driver = createDriver("driver4@vanep.com", "33344455566");
    AssistantModel assistant = createAssistant("assistant4@vanep.com", "77788899900");
    AssistantInviteModel invite = buildInvite(driver, assistant);
    AssistantInviteModel saved = inviteRepository.save(invite);

    inviteRepository.delete(saved);

    assertThat(inviteRepository.findByToken(saved.getToken())).isEmpty();
    assertThat(inviteRepository.findAll()).isEmpty();
  }

  private DriverModel createDriver(String email, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.DRIVER);
    user.setName("Driver");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    DriverModel driver = new DriverModel();
    driver.setUser(user);
    driver.setDisplayName(driver.getUser().getName());
    return driverRepository.save(driver);
  }

  private AssistantModel createAssistant(String email, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Assistant User");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    AssistantModel assistant = new AssistantModel();
    assistant.setUser(user);
    return assistantRepository.save(assistant);
  }

  private AssistantInviteModel buildInvite(DriverModel driver, AssistantModel assistant) {
    AssistantInviteModel invite = new AssistantInviteModel();
    invite.setDriver(driver);
    invite.setAssistant(assistant);
    invite.setExpiresAt(Instant.now().plus(72, ChronoUnit.HOURS));
    return invite;
  }
}
