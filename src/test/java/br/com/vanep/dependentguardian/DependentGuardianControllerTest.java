package br.com.vanep.dependentguardian;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Invite, accept, approval, permissions, removal and leave of a secondary guardian. */
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DependentGuardianControllerTest {

  private static final String OWNER = "owner@vanep.com";
  private static final String GUARDIAN = "guardian@vanep.com";
  private static final String STRANGER = "stranger@vanep.com";
  private static final String ALL_ON =
      "{\"canEditSchoolDays\":true,\"canEditDetails\":true,\"canViewContract\":true}";
  private static final String ONLY_DAYS =
      "{\"canEditSchoolDays\":true,\"canEditDetails\":false,\"canViewContract\":false}";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private DependentRepository dependents;
  @Autowired private DependentGuardianRepository guardians;
  @Autowired private NotificationRepository notifications;

  private MockMvc mockMvc;
  private ClientModel owner;
  private ClientModel guardian;
  private DependentModel lia;
  private String base;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    owner = createClient(OWNER, "Marta Souza", "10000000001");
    guardian = createClient(GUARDIAN, "Paulo Lima", "20000000002");
    createClient(STRANGER, "Rita Alves", "30000000003");
    lia = createDependent(owner, "Lia Souza", LocalDate.of(2016, 3, 9), "52998224725");
    base = "/api/dependent/" + lia.getToken();
  }

  // Invite

  @Test
  void ownerCreatesAnInviteWithTheChosenPermissions() throws Exception {
    send(post(base + "/guardian-invite"), OWNER, ONLY_DAYS)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("INVITED"))
        .andExpect(jsonPath("$.code").value(matchesPattern("[A-HJ-NP-Z2-9]{12}")))
        .andExpect(jsonPath("$.guardianName").value(nullValue()))
        .andExpect(jsonPath("$.canEditSchoolDays").value(true))
        .andExpect(jsonPath("$.canEditDetails").value(false))
        .andExpect(jsonPath("$.canViewContract").value(false));

    Instant expiresAt = guardians.findByDependentId(lia.getId()).orElseThrow().getExpiresAt();
    assertThat(expiresAt)
        .isBetween(
            Instant.now().plus(71, ChronoUnit.HOURS), Instant.now().plus(73, ChronoUnit.HOURS));
  }

  @Test
  void onlyTheOwnerInvites() throws Exception {
    send(post(base + "/guardian-invite"), STRANGER, ALL_ON)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent.forbidden"));
    send(post("/api/dependent/missing/guardian-invite"), OWNER, ALL_ON)
        .andExpect(status().isNotFound());

    activeGuardian();
    send(post(base + "/guardian-invite"), GUARDIAN, ALL_ON).andExpect(status().isForbidden());
  }

  @Test
  void aMissingPermissionIsRejected() throws Exception {
    send(post(base + "/guardian-invite"), OWNER, "{\"canEditSchoolDays\":true}")
        .andExpect(status().isBadRequest());
    assertThat(guardians.findByDependentId(lia.getId())).isEmpty();
  }

  @Test
  void aSecondInviteConflictsWhileTheFirstIsValid() throws Exception {
    invite();
    send(post(base + "/guardian-invite"), OWNER, ALL_ON)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("dependent_guardian.already_exists"));
  }

  @Test
  void anActiveGuardianBlocksANewInviteEvenAfterTheCodeExpired() throws Exception {
    activeGuardian();
    expire();

    send(post(base + "/guardian-invite"), OWNER, ALL_ON)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("dependent_guardian.already_exists"));
    call(get(base), GUARDIAN).andExpect(status().isOk()); // the 72h only limit the invite
  }

  @Test
  void anExpiredInviteGivesWayToANewCode() throws Exception {
    String old = invite();
    expire();

    String fresh = invite();

    assertThat(fresh).isNotEqualTo(old);
    call(get("/api/guardian-invites/" + old), GUARDIAN)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("dependent_guardian.invite.not_found"));
    call(get("/api/guardian-invites/" + fresh), GUARDIAN).andExpect(status().isOk());
  }

  // Owner reads

  @Test
  void ownerSeesTheGuardianOnlyAfterSomeoneAccepted() throws Exception {
    call(get(base + "/guardian"), OWNER)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("dependent_guardian.not_found"));
    String code = invite();
    call(get(base + "/guardian"), OWNER)
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.guardianName").value(nullValue()));

    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN)
        .andExpect(status().isNoContent());

    call(get(base + "/guardian"), OWNER)
        .andExpect(jsonPath("$.status").value("AWAITING_APPROVAL"))
        .andExpect(jsonPath("$.guardianName").value("Paulo Lima"))
        .andExpect(jsonPath("$.code").value(nullValue()));
    call(get(base + "/guardian"), STRANGER).andExpect(status().isForbidden());
    call(get(base + "/guardian"), GUARDIAN).andExpect(status().isForbidden());
  }

  // Preview and accept

  @Test
  void previewShowsTheChildAndTheOwnersFirstNameOnly() throws Exception {
    String code = invite();

    call(get("/api/guardian-invites/" + code), GUARDIAN)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dependentName").value("Lia Souza"))
        .andExpect(jsonPath("$.ownerFirstName").value("Marta"))
        .andExpect(jsonPath("$.expiresAt").exists())
        .andExpect(jsonPath("$.possibleDuplicate").value(false))
        .andExpect(jsonPath("$.ownerEmail").doesNotExist());
  }

  @Test
  void previewWarnsWhenNameAndBirthDateMatch() throws Exception {
    String code = invite();
    createDependent(guardian, " lia souza ", LocalDate.of(2016, 3, 9), null);

    call(get("/api/guardian-invites/" + code), GUARDIAN)
        .andExpect(jsonPath("$.possibleDuplicate").value(true));
  }

  @Test
  void sameNameWithAnotherBirthDateIsNotADuplicate() throws Exception {
    String code = invite();
    createDependent(guardian, "Lia Souza", LocalDate.of(2018, 1, 1), null);

    call(get("/api/guardian-invites/" + code), GUARDIAN)
        .andExpect(jsonPath("$.possibleDuplicate").value(false));
  }

  @Test
  void acceptingLeavesTheGuardianWaitingForTheOwner() throws Exception {
    String code = invite();

    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN)
        .andExpect(status().isNoContent());

    DependentGuardianModel row = guardians.findByDependentId(lia.getId()).orElseThrow();
    assertThat(row.getStatus()).isEqualTo(DependentGuardianStatus.AWAITING_APPROVAL);
    assertThat(row.getClientId()).isEqualTo(guardian.getId());
    assertThat(row.getAcceptedAt()).isNotNull();
    call(get(base), GUARDIAN).andExpect(status().isForbidden());
    assertNotified(
        owner,
        NotificationType.GUARDIAN_INVITE_ACCEPTED,
        "Paulo aceitou o convite para acompanhar Lia Souza. Aprove para liberar o acesso.");
  }

  @Test
  void theCodeIsSingleUse() throws Exception {
    String code = invite();
    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN);

    call(post("/api/guardian-invites/" + code + "/accept"), STRANGER)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("dependent_guardian.invite.used"));
    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN)
        .andExpect(status().isConflict());
    call(get("/api/guardian-invites/" + code), STRANGER).andExpect(status().isConflict());
    assertThat(guardians.findByDependentId(lia.getId()).orElseThrow().getClientId())
        .isEqualTo(guardian.getId());
  }

  @Test
  void theOwnerCannotAcceptHisOwnInvite() throws Exception {
    String code = invite();

    call(post("/api/guardian-invites/" + code + "/accept"), OWNER)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("dependent_guardian.invite.own_dependent"));
    call(get("/api/guardian-invites/" + code), OWNER).andExpect(status().isUnprocessableContent());
  }

  @Test
  void anExpiredCodeIsRefused() throws Exception {
    String code = invite();
    expire();

    call(get("/api/guardian-invites/" + code), GUARDIAN)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("dependent_guardian.invite.expired"));
    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN)
        .andExpect(status().isUnprocessableContent());
    assertThat(guardians.findByDependentId(lia.getId()).orElseThrow().getClientId()).isNull();
  }

  @Test
  void anUnknownCodeIsNotFound() throws Exception {
    call(get("/api/guardian-invites/NOPE12345678"), GUARDIAN).andExpect(status().isNotFound());
    call(post("/api/guardian-invites/NOPE12345678/accept"), GUARDIAN)
        .andExpect(status().isNotFound());
  }

  @Test
  void twoClientsAcceptingAtOnceLeaveOneWinner() throws Exception {
    String code = invite();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Integer> first = pool.submit(acceptAfter(start, code, GUARDIAN));
      Future<Integer> second = pool.submit(acceptAfter(start, code, STRANGER));
      start.countDown();

      assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(204, 409);
    } finally {
      pool.shutdownNow();
    }
    assertThat(guardians.findByDependentId(lia.getId()).orElseThrow().getStatus())
        .isEqualTo(DependentGuardianStatus.AWAITING_APPROVAL);
  }

  // Approve

  @Test
  void approvingGivesTheGuardianAccess() throws Exception {
    accepted();

    call(post(base + "/guardian/approve"), OWNER)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    call(get(base), GUARDIAN)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.guardianAccess.ownerName").value("Marta Souza"));
    assertNotified(
        guardian, NotificationType.GUARDIAN_APPROVED, "Marta liberou o seu acesso a Lia Souza.");
  }

  @Test
  void approvalNeedsAnAcceptedInvite() throws Exception {
    call(post(base + "/guardian/approve"), OWNER).andExpect(status().isNotFound());
    invite();
    call(post(base + "/guardian/approve"), OWNER)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("dependent_guardian.not_awaiting_approval"));
  }

  @Test
  void theGuardianCannotApproveHimself() throws Exception {
    accepted();

    call(post(base + "/guardian/approve"), GUARDIAN).andExpect(status().isForbidden());
    assertThat(guardians.findByDependentId(lia.getId()).orElseThrow().isActive()).isFalse();
  }

  // Permissions

  @Test
  void ownerChangesThePermissionsAndTheActiveGuardianIsTold() throws Exception {
    activeGuardian();

    send(put(base + "/guardian/permissions"), OWNER, ONLY_DAYS)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canEditDetails").value(false));

    call(get(base), GUARDIAN)
        .andExpect(jsonPath("$.guardianAccess.canEditSchoolDays").value(true))
        .andExpect(jsonPath("$.guardianAccess.canEditDetails").value(false));
    assertNotified(
        guardian,
        NotificationType.GUARDIAN_PERMISSIONS_CHANGED,
        "Marta alterou o que você pode fazer em Lia Souza.");
  }

  @Test
  void changingAPendingInviteNotifiesNobody() throws Exception {
    invite();

    send(put(base + "/guardian/permissions"), OWNER, ONLY_DAYS).andExpect(status().isOk());

    assertThat(notifications.findAll()).isEmpty();
  }

  @Test
  void theGuardianCannotChangeHisOwnPermissions() throws Exception {
    activeGuardian();

    send(put(base + "/guardian/permissions"), GUARDIAN, ALL_ON).andExpect(status().isForbidden());
  }

  // Remove and leave

  @Test
  void ownerRemovesTheGuardian() throws Exception {
    activeGuardian();

    call(delete(base + "/guardian"), OWNER).andExpect(status().isNoContent());

    call(get(base), GUARDIAN).andExpect(status().isForbidden());
    assertNotified(
        guardian, NotificationType.GUARDIAN_REMOVED, "Marta removeu o seu acesso a Lia Souza.");
    invite(); // the slot is free again
  }

  @Test
  void cancellingAnUnusedInviteKillsTheCode() throws Exception {
    String code = invite();

    call(delete(base + "/guardian"), OWNER).andExpect(status().isNoContent());

    call(post("/api/guardian-invites/" + code + "/accept"), GUARDIAN)
        .andExpect(status().isNotFound());
    assertThat(notifications.findAll()).isEmpty();
  }

  @Test
  void ownerRejectsAnAcceptedInvite() throws Exception {
    accepted();

    call(delete(base + "/guardian"), OWNER).andExpect(status().isNoContent());

    assertThat(guardians.findByDependentId(lia.getId())).isEmpty();
    assertNotified(
        guardian, NotificationType.GUARDIAN_REMOVED, "Marta removeu o seu acesso a Lia Souza.");
  }

  @Test
  void theGuardianCannotRemoveHimselfThroughTheOwnersRoute() throws Exception {
    activeGuardian();

    call(delete(base + "/guardian"), GUARDIAN).andExpect(status().isForbidden());
  }

  @Test
  void theGuardianLeavesAndTheOwnerIsTold() throws Exception {
    activeGuardian();

    call(delete("/api/clients/me/shared-dependents/" + lia.getToken()), GUARDIAN)
        .andExpect(status().isNoContent());

    call(get(base), GUARDIAN).andExpect(status().isForbidden());
    assertNotified(owner, NotificationType.GUARDIAN_LEFT, "Paulo deixou de acompanhar Lia Souza.");
  }

  @Test
  void onlyTheGuardianCanLeave() throws Exception {
    activeGuardian();

    call(delete("/api/clients/me/shared-dependents/" + lia.getToken()), STRANGER)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("dependent_guardian.not_found"));
    call(delete("/api/clients/me/shared-dependents/" + lia.getToken()), OWNER)
        .andExpect(status().isNotFound());
    assertThat(guardians.findByDependentId(lia.getId())).isPresent();
  }

  @Test
  void deletingTheDependentRemovesTheGuardianForGood() throws Exception {
    activeGuardian();

    call(delete(base), OWNER).andExpect(status().isNoContent());
    call(post(base + "/restore"), OWNER).andExpect(status().isOk());

    call(get(base), GUARDIAN).andExpect(status().isForbidden());
    assertNotified(
        guardian, NotificationType.GUARDIAN_REMOVED, "Marta removeu o seu acesso a Lia Souza.");
  }

  // Helpers

  private Callable<Integer> acceptAfter(CountDownLatch start, String code, String email) {
    return () -> {
      start.await();
      return call(post("/api/guardian-invites/" + code + "/accept"), email)
          .andReturn()
          .getResponse()
          .getStatus();
    };
  }

  private String invite() throws Exception {
    String body =
        send(post(base + "/guardian-invite"), OWNER, ALL_ON)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.code");
  }

  private void accepted() throws Exception {
    call(post("/api/guardian-invites/" + invite() + "/accept"), GUARDIAN)
        .andExpect(status().isNoContent());
    notifications.deleteAll();
  }

  private void activeGuardian() throws Exception {
    accepted();
    call(post(base + "/guardian/approve"), OWNER).andExpect(status().isOk());
    notifications.deleteAll();
  }

  private void expire() {
    DependentGuardianModel row = guardians.findByDependentId(lia.getId()).orElseThrow();
    row.setExpiresAt(Instant.now().minusSeconds(1));
    guardians.save(row);
  }

  private void assertNotified(ClientModel recipient, NotificationType type, String body) {
    List<NotificationModel> sent = notifications.findAll();
    assertThat(sent).hasSize(1);
    assertThat(sent.getFirst().getUserId()).isEqualTo(recipient.getUser().getId());
    assertThat(sent.getFirst().getType()).isEqualTo(type);
    assertThat(sent.getFirst().getBody()).isEqualTo(body);
    assertThat(sent.getFirst().getData()).containsEntry("dependentToken", lia.getToken());
  }

  private ResultActions call(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
      String email)
      throws Exception {
    return mockMvc.perform(request.with(jwtFor(email)));
  }

  private ResultActions send(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
      String email,
      String json)
      throws Exception {
    return mockMvc.perform(
        request.with(jwtFor(email)).contentType(MediaType.APPLICATION_JSON).content(json));
  }

  private ClientModel createClient(String email, String name, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName(name);
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);
    ClientModel client = new ClientModel();
    client.setUser(user);
    return clients.save(client);
  }

  private DependentModel createDependent(
      ClientModel client, String name, LocalDate birthDate, String document) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    dependent.setBirthDate(birthDate);
    dependent.setDocument(document);
    return dependents.save(dependent);
  }

  private static JwtRequestPostProcessor jwtFor(String email) {
    return jwt()
        .jwt(token -> token.subject(email).claim("roles", List.of("ROLE_CLIENT")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_CLIENT"),
            new SimpleGrantedAuthority("list_dependents"),
            new SimpleGrantedAuthority("show_dependent"),
            new SimpleGrantedAuthority("update_dependent"),
            new SimpleGrantedAuthority("delete_dependent"));
  }
}
