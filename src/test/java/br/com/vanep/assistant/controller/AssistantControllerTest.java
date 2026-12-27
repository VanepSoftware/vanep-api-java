package br.com.vanep.assistant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.enums.AssistantInviteStatus;
import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.assistant.service.AssistantInviteService;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Limit;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class AssistantControllerTest {

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private DriverRepository drivers;
  @Autowired private AssistantRepository assistants;
  @Autowired private AssistantInviteRepository invites;
  @Autowired private AssistantInviteService inviteService;
  @Autowired private VehicleRepository vehicles;

  private MockMvc mockMvc;

  private String driverEmail;
  private String driverUid;
  private DriverModel driver;

  private String otherDriverEmail;
  private String otherDriverUid;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    UserModel driverUser =
        createUser(UserType.DRIVER, "Main Driver", "driver@vanep.com", "12345678909");
    driverUid = driverUser.getToken();
    driverEmail = driverUser.getEmail();
    driver = createDriver(driverUser);

    UserModel otherDriverUser =
        createUser(UserType.DRIVER, "Other Driver", "otherdriver@vanep.com", "98765432109");
    otherDriverUid = otherDriverUser.getToken();
    otherDriverEmail = otherDriverUser.getEmail();
    createDriver(otherDriverUser);
  }

  @Test
  void createInviteHappyPath() throws Exception {
    AssistantModel assistant = createAssistant("assistant@vanep.com", "11122233344");

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"assistant@vanep.com\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.token").isNotEmpty())
        .andExpect(jsonPath("$.assistantEmail").value("assistant@vanep.com"))
        .andExpect(jsonPath("$.status").value("PENDING"));

    AssistantModel updated = assistants.findById(assistant.getId()).orElseThrow();
    assertThat(updated.getStatus()).isEqualTo(AssistantStatus.PENDING);
    assertThat(invites.findAll()).hasSize(1);
  }

  @Test
  void createInviteReturnsNotFoundWhenEmailMissing() throws Exception {
    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"missing@vanep.com\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("assistant.invite.email_not_found"));
  }

  @Test
  void createInviteReturnsConflictForClientEmail() throws Exception {
    createUser(UserType.CLIENT, "Client", "client@vanep.com", "22233344455");

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"client@vanep.com\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("assistant.invite.wrong_user_type"));
  }

  @Test
  void createInviteReturnsConflictWhenAssistantAlreadyActive() throws Exception {
    AssistantModel assistant = createAssistant("active@vanep.com", "33344455566");
    assistant.setStatus(AssistantStatus.ACTIVE);
    assistant.setDriver(driver);
    assistants.save(assistant);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"active@vanep.com\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("assistant.invite.not_unlinked"));
  }

  @Test
  void createInviteReturnsConflictWhenAssistantPendingFromAnotherDriver() throws Exception {
    AssistantModel assistant = createAssistant("pending@vanep.com", "44455566677");
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);

    DriverModel otherDriver =
        drivers
            .findByUserId(users.findByEmail(otherDriverEmail).orElseThrow().getId())
            .orElseThrow();
    saveInvite(otherDriver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"pending@vanep.com\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void resendCancelsPreviousPendingInviteFromSameDriver() throws Exception {
    AssistantModel assistant = createAssistant("resend@vanep.com", "55566677788");
    AssistantInviteModel previous =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"resend@vanep.com\"}"))
        .andExpect(status().isCreated());

    AssistantInviteModel cancelled = invites.findById(previous.getId()).orElseThrow();
    assertThat(cancelled.getStatus()).isEqualTo(AssistantInviteStatus.CANCELLED);
    assertThat(
            invites.findAll().stream().filter(i -> i.getStatus() == AssistantInviteStatus.PENDING))
        .hasSize(1);
    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.PENDING);
  }

  @Test
  void createInviteReturnsConflictDuringRejectionCooldown() throws Exception {
    AssistantModel assistant = createAssistant("cooldown@vanep.com", "66677788899");
    AssistantInviteModel rejected =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));
    rejected.setStatus(AssistantInviteStatus.REJECTED);
    rejected.setRespondedAt(Instant.now().minus(2, ChronoUnit.DAYS));
    invites.save(rejected);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"cooldown@vanep.com\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void otherDriverMayInviteAfterRejectionDuringCooldown() throws Exception {
    AssistantModel assistant = createAssistant("otherinvite@vanep.com", "77788899900");
    AssistantInviteModel rejected =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));
    rejected.setStatus(AssistantInviteStatus.REJECTED);
    rejected.setRespondedAt(Instant.now().minus(2, ChronoUnit.DAYS));
    invites.save(rejected);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(otherDriverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"otherinvite@vanep.com\"}"))
        .andExpect(status().isCreated());
  }

  @Test
  void cancelInviteByOwnerDriver() throws Exception {
    AssistantModel assistant = createAssistant("cancel@vanep.com", "88899900011");
    AssistantInviteModel invite =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);

    mockMvc
        .perform(delete("/api/assistants/invites/" + invite.getToken()).with(driverJwt()))
        .andExpect(status().isNoContent());

    assertThat(invites.findById(invite.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.CANCELLED);
    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.UNLINKED);
  }

  @Test
  void cancelInviteForbiddenForOtherDriver() throws Exception {
    AssistantModel assistant = createAssistant("forbidcancel@vanep.com", "99900011122");
    AssistantInviteModel invite =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(delete("/api/assistants/invites/" + invite.getToken()).with(otherDriverJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void lazyExpiryAllowsNewInvite() throws Exception {
    AssistantModel assistant = createAssistant("expired@vanep.com", "10111213141");
    AssistantInviteModel expired =
        saveInvite(driver, assistant, Instant.now().minus(1, ChronoUnit.HOURS));
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(driverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"expired@vanep.com\"}"))
        .andExpect(status().isCreated());

    assertThat(invites.findById(expired.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.EXPIRED);
    assertThat(
            invites.findAll().stream().filter(i -> i.getStatus() == AssistantInviteStatus.PENDING))
        .hasSize(1);
  }

  @Test
  void anOverdueInviteIsRefusedAsExpiredBeforeAndAfterTheSweep() throws Exception {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    AssistantInviteModel invite = saveOverdueInvite(assistant);

    assertPendingInviteRoutesAnswerExpired(assistant);
    assertThat(invites.findById(invite.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.PENDING);

    assertThat(inviteService.expireOverdue(Instant.now(), 200)).isEqualTo(1);

    AssistantInviteModel expired = invites.findById(invite.getId()).orElseThrow();
    assertThat(expired.getStatus()).isEqualTo(AssistantInviteStatus.EXPIRED);
    assertThat(expired.getRespondedAt()).isNotNull();
    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.UNLINKED);
    assertPendingInviteRoutesAnswerExpired(assistant);
  }

  @Test
  void cancelInviteReturnsConflictForAnOverdueInvite() throws Exception {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    AssistantInviteModel invite = saveOverdueInvite(assistant);

    mockMvc
        .perform(delete("/api/assistants/invites/" + invite.getToken()).with(driverJwt()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("assistant.invite.not_pending"));
  }

  @Test
  void anExpiredInviteIsForgottenAfterANewerOneIsAnswered() throws Exception {
    AssistantModel assistant = createAssistant("former@vanep.com", "10111213142");
    saveOverdueInvite(assistant);
    inviteService.expireOverdue(Instant.now(), 200);
    acceptedInvite(driver, assistant);

    mockMvc
        .perform(get("/api/assistants/me/invite").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNotFound());
  }

  @Test
  void theSweepLeavesInvitesInsideTheDeadlineAndAnsweredOnesAlone() {
    AssistantModel waiting = createAssistant("waiting@vanep.com", "10111213143");
    waiting.setStatus(AssistantStatus.PENDING);
    assistants.save(waiting);
    AssistantInviteModel open =
        saveInvite(driver, waiting, Instant.now().plus(1, ChronoUnit.HOURS));
    AssistantModel linked =
        createLinkedAssistant("linked@vanep.com", "10111213144", AssistantStatus.ACTIVE);
    acceptedInvite(driver, linked);

    assertThat(inviteService.expireOverdue(Instant.now(), 200)).isZero();

    assertThat(invites.findById(open.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.PENDING);
    assertThat(assistants.findById(waiting.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.PENDING);
    assertThat(assistants.findById(linked.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.ACTIVE);
  }

  @Test
  void theSweepExpiresTheInviteOfADriverRemovedMeanwhile() throws Exception {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    saveOverdueInvite(assistant);
    drivers.delete(driver);

    assertThat(inviteService.expireOverdue(Instant.now(), 200)).isEqualTo(1);

    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.UNLINKED);
    assertThat(invites.findOverduePendingIds(Instant.now(), Limit.of(200))).isEmpty();
    assertPendingInviteRoutesAnswerExpired(assistant);
  }

  @Test
  void theSweepExpiresTheInviteOfAnAssistantRemovedMeanwhile() {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    saveOverdueInvite(assistant);
    assistants.delete(assistant);

    assertThat(inviteService.expireOverdue(Instant.now(), 200)).isEqualTo(1);

    assertThat(invites.findOverduePendingIds(Instant.now(), Limit.of(200))).isEmpty();
  }

  @Test
  void anotherDriverMayInviteAfterTheSweepExpiresTheInvite() throws Exception {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    saveOverdueInvite(assistant);
    inviteService.expireOverdue(Instant.now(), 200);

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(otherDriverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"overdue@vanep.com\"}"))
        .andExpect(status().isCreated());

    mockMvc
        .perform(get("/api/assistants/me/invite").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driver.name").value("Other Driver Vans"));
  }

  @Test
  void anUnlinkedAssistantHasNoInviteWhenTheLastDriverWasRemoved() throws Exception {
    AssistantModel assistant = createAssistant("former@vanep.com", "10111213142");
    acceptedInvite(driver, assistant);
    drivers.delete(driver);

    mockMvc
        .perform(get("/api/assistants/me/invite").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("assistant.invite.not_found"));
  }

  @Test
  void getMeHidesAnOverdueInvite() throws Exception {
    AssistantModel assistant = createAssistant("overdue@vanep.com", "10111213142");
    saveOverdueInvite(assistant);

    mockMvc
        .perform(get("/api/assistants/me").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pendingInvite").value(nullValue()));
  }

  @Test
  void driverCanPauseResumeAndRevokeActiveAssistant() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("linked@vanep.com", "12131415161", AssistantStatus.ACTIVE);

    mockMvc
        .perform(post("/api/assistants/" + assistant.getToken() + "/pause").with(driverJwt()))
        .andExpect(status().isNoContent());
    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.INACTIVE);

    mockMvc
        .perform(post("/api/assistants/" + assistant.getToken() + "/resume").with(driverJwt()))
        .andExpect(status().isNoContent());
    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.ACTIVE);

    mockMvc
        .perform(post("/api/assistants/" + assistant.getToken() + "/revoke").with(driverJwt()))
        .andExpect(status().isNoContent());

    AssistantModel revoked = assistants.findById(assistant.getId()).orElseThrow();
    assertThat(revoked.getStatus()).isEqualTo(AssistantStatus.UNLINKED);
    assertThat(revoked.getDriver()).isNull();
  }

  @Test
  void assistantCanRevokeOwnActiveLink() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("selfrevoke@vanep.com", "13141516171", AssistantStatus.ACTIVE);
    UserModel assistantUser = assistant.getUser();

    mockMvc
        .perform(post("/api/assistants/me/revoke").with(assistantJwt(assistantUser)))
        .andExpect(status().isNoContent());

    AssistantModel revoked = assistants.findById(assistant.getId()).orElseThrow();
    assertThat(revoked.getStatus()).isEqualTo(AssistantStatus.UNLINKED);
    assertThat(revoked.getDriver()).isNull();
  }

  @Test
  void listReturnsActiveAndInactiveAssistantsForDriver() throws Exception {
    createLinkedAssistant("listed-active@vanep.com", "14151617181", AssistantStatus.ACTIVE);
    createLinkedAssistant("listed-inactive@vanep.com", "15161718191", AssistantStatus.INACTIVE);
    createAssistant("unlinked@vanep.com", "16171819202");

    mockMvc
        .perform(get("/api/assistants").with(driverJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2));
  }

  @Test
  void getMeReturnsSummaryForAssistant() throws Exception {
    AssistantModel assistant = createAssistant("profile@vanep.com", "17181920212");
    assistants.save(assistant);

    mockMvc
        .perform(get("/api/assistants/me").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(assistant.getToken()))
        .andExpect(jsonPath("$.user.name").value("Assistant"))
        .andExpect(jsonPath("$.user.email").value("profile@vanep.com"))
        .andExpect(jsonPath("$.user.type").value("ASSISTANT"))
        .andExpect(jsonPath("$.photo").doesNotExist())
        .andExpect(jsonPath("$.status").value("UNLINKED"))
        .andExpect(jsonPath("$.activatedAt").doesNotExist())
        .andExpect(jsonPath("$.email").doesNotExist());
  }

  @Test
  void getMeIncludesPendingInviteWhenAssistantIsPending() throws Exception {
    AssistantModel assistant = createAssistant("pending-profile@vanep.com", "18192021222");
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);
    saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(get("/api/assistants/me").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.pendingInvite.driver.name").value("Main Driver Vans"));
  }

  @Test
  void getMeCountsDriversTheAssistantWorkedWithBefore() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("history@vanep.com", "19202122232", AssistantStatus.ACTIVE);
    DriverModel formerDriver =
        createDriver(createUser(UserType.DRIVER, "Former", "former@vanep.com", "52998224725"));
    acceptedInvite(formerDriver, assistant);
    acceptedInvite(formerDriver, assistant);
    acceptedInvite(driver, assistant);

    mockMvc
        .perform(get("/api/assistants/me").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.formerLinkCount").value(1));
  }

  @Test
  void myVansShowsTheMainVehicleOfTheLinkedDriver() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("vans@vanep.com", "20212223242", AssistantStatus.ACTIVE);
    saveVehicle(driver, "ABC1D23", "Sprinter");
    saveVehicle(driver, "XYZ9F87", "Ducato");

    mockMvc
        .perform(get("/api/assistants/me/vans").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].plate").value("ABC1D23"))
        .andExpect(jsonPath("$[0].model").value("Sprinter"))
        .andExpect(jsonPath("$[0].driverToken").value(driver.getToken()))
        .andExpect(jsonPath("$[0].driverName").value("Main Driver Vans"))
        .andExpect(jsonPath("$[0].studentCount").value(0))
        .andExpect(jsonPath("$[0].hasRouteToday").value(false));
  }

  @Test
  void myVansIsEmptyForAnUnlinkedAssistant() throws Exception {
    AssistantModel assistant = createAssistant("novans@vanep.com", "21222324252");
    saveVehicle(driver, "ABC1D23", "Sprinter");

    mockMvc
        .perform(get("/api/assistants/me/vans").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void myStudentsIsEmptyWhenTheShiftHasNoPassengers() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("students@vanep.com", "22232425262", AssistantStatus.ACTIVE);
    VehicleModel vehicle = saveVehicle(driver, "ABC1D23", "Sprinter");

    mockMvc
        .perform(
            get("/api/assistants/me/vans/" + vehicle.getToken() + "/students")
                .param("shift", "MORNING")
                .with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void myStudentsIsNotFoundForAVanOfAnotherDriver() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("foreign@vanep.com", "23242526272", AssistantStatus.ACTIVE);
    DriverModel stranger =
        createDriver(createUser(UserType.DRIVER, "Stranger", "stranger@vanep.com", "39053344705"));
    VehicleModel vehicle = saveVehicle(stranger, "QWE4R56", "Master");

    mockMvc
        .perform(
            get("/api/assistants/me/vans/" + vehicle.getToken() + "/students")
                .param("shift", "MORNING")
                .with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNotFound());
  }

  @Test
  void myStudentsRequiresTheShift() throws Exception {
    AssistantModel assistant =
        createLinkedAssistant("noshift@vanep.com", "24252627282", AssistantStatus.ACTIVE);
    VehicleModel vehicle = saveVehicle(driver, "ABC1D23", "Sprinter");

    mockMvc
        .perform(
            get("/api/assistants/me/vans/" + vehicle.getToken() + "/students")
                .with(assistantJwt(assistant.getUser())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void myVansUnauthorizedWithoutJwt() throws Exception {
    mockMvc.perform(get("/api/assistants/me/vans")).andExpect(status().isUnauthorized());
  }

  @Test
  void getMeForbiddenForDriver() throws Exception {
    mockMvc.perform(get("/api/assistants/me").with(driverJwt())).andExpect(status().isForbidden());
  }

  @Test
  void getMeUnauthorizedWithoutJwt() throws Exception {
    mockMvc.perform(get("/api/assistants/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void getPendingInviteReturnsDriverSummary() throws Exception {
    AssistantModel assistant = createAssistant("invite-me@vanep.com", "20212223242");
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);
    saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(get("/api/assistants/me/invite").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driver.name").value("Main Driver Vans"));
  }

  @Test
  void acceptPendingInviteActivatesAssistant() throws Exception {
    AssistantModel assistant = createAssistant("accept-me@vanep.com", "21222324252");
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);
    AssistantInviteModel invite =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(post("/api/assistants/me/invite/accept").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNoContent());

    AssistantModel updated = assistants.findById(assistant.getId()).orElseThrow();
    assertThat(updated.getStatus()).isEqualTo(AssistantStatus.ACTIVE);
    assertThat(updated.getDriver().getId()).isEqualTo(driver.getId());
    assertThat(invites.findById(invite.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.ACCEPTED);
  }

  @Test
  void rejectPendingInviteUnlinksAssistant() throws Exception {
    AssistantModel assistant = createAssistant("reject-me@vanep.com", "22232425262");
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);
    AssistantInviteModel invite =
        saveInvite(driver, assistant, Instant.now().plus(72, ChronoUnit.HOURS));

    mockMvc
        .perform(post("/api/assistants/me/invite/reject").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNoContent());

    assertThat(assistants.findById(assistant.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.UNLINKED);
    assertThat(invites.findById(invite.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.REJECTED);
  }

  @Test
  void getPendingInviteReturnsNotFoundWhenUnlinked() throws Exception {
    AssistantModel assistant = createAssistant("no-invite@vanep.com", "23242526272");

    mockMvc
        .perform(get("/api/assistants/me/invite").with(assistantJwt(assistant.getUser())))
        .andExpect(status().isNotFound());
  }

  @Test
  void aDriverWhoseEmailChangedStillManagesAssistantsEvenWhenSubMatchesAnotherDriver()
      throws Exception {
    AssistantModel unlinked = createAssistant("stale-invite@vanep.com", "25262728293");
    AssistantModel linked =
        createLinkedAssistant("stale-linked@vanep.com", "26272829304", AssistantStatus.ACTIVE);
    JwtRequestPostProcessor staleDriver =
        jwt()
            .jwt(
                t ->
                    t.claim("uid", driverUid)
                        .claim("roles", List.of("ROLE_DRIVER"))
                        .subject(otherDriverEmail))
            .authorities(
                new SimpleGrantedAuthority("ROLE_DRIVER"),
                new SimpleGrantedAuthority("create_assistant_invite"),
                new SimpleGrantedAuthority("cancel_assistant_invite"),
                new SimpleGrantedAuthority("list_assistants"),
                new SimpleGrantedAuthority("pause_assistant"),
                new SimpleGrantedAuthority("resume_assistant"),
                new SimpleGrantedAuthority("revoke_assistant"));

    mockMvc
        .perform(get("/api/assistants").with(staleDriver))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));

    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(staleDriver)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"stale-invite@vanep.com\"}"))
        .andExpect(status().isCreated());
    AssistantInviteModel created =
        invites
            .findByAssistantIdAndStatus(unlinked.getId(), AssistantInviteStatus.PENDING)
            .orElseThrow();
    assertThat(created.getDriver().getId()).isEqualTo(driver.getId());

    mockMvc
        .perform(delete("/api/assistants/invites/" + created.getToken()).with(staleDriver))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(post("/api/assistants/" + linked.getToken() + "/pause").with(staleDriver))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(post("/api/assistants/" + linked.getToken() + "/resume").with(staleDriver))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(post("/api/assistants/" + linked.getToken() + "/revoke").with(staleDriver))
        .andExpect(status().isNoContent());
  }

  @Test
  void driverAssistantRoutesWithoutUidAreRejected() throws Exception {
    AssistantModel pending = createAssistant("nouid-invite@vanep.com", "27282930315");
    pending.setStatus(AssistantStatus.PENDING);
    assistants.save(pending);
    AssistantInviteModel invite =
        saveInvite(driver, pending, Instant.now().plus(72, ChronoUnit.HOURS));
    AssistantModel active =
        createLinkedAssistant("nouid-active@vanep.com", "28293031326", AssistantStatus.ACTIVE);
    AssistantModel inactive =
        createLinkedAssistant("nouid-inactive@vanep.com", "29303132337", AssistantStatus.INACTIVE);

    JwtRequestPostProcessor noUid =
        jwt()
            .jwt(t -> t.subject(driverEmail))
            .authorities(
                new SimpleGrantedAuthority("ROLE_DRIVER"),
                new SimpleGrantedAuthority("create_assistant_invite"),
                new SimpleGrantedAuthority("cancel_assistant_invite"),
                new SimpleGrantedAuthority("list_assistants"),
                new SimpleGrantedAuthority("pause_assistant"),
                new SimpleGrantedAuthority("resume_assistant"),
                new SimpleGrantedAuthority("revoke_assistant"));

    mockMvc
        .perform(get("/api/assistants").with(noUid))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("auth.unauthenticated"));
    mockMvc
        .perform(
            post("/api/assistants/invites")
                .with(noUid)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"missing@vanep.com\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("auth.unauthenticated"));

    mockMvc
        .perform(delete("/api/assistants/invites/" + invite.getToken()).with(noUid))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post("/api/assistants/" + active.getToken() + "/pause").with(noUid))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post("/api/assistants/" + inactive.getToken() + "/resume").with(noUid))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post("/api/assistants/" + active.getToken() + "/revoke").with(noUid))
        .andExpect(status().isForbidden());

    assertThat(invites.findById(invite.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantInviteStatus.PENDING);
    assertThat(assistants.findById(active.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.ACTIVE);
    assertThat(assistants.findById(inactive.getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.INACTIVE);
  }

  private JwtRequestPostProcessor assistantJwt(UserModel assistantUser) {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", assistantUser.getToken())
                    .claim("roles", List.of("ROLE_ASSISTANT"))
                    .subject(assistantUser.getEmail()))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ASSISTANT"),
            new SimpleGrantedAuthority("show_assistant"),
            new SimpleGrantedAuthority("update_assistant"),
            new SimpleGrantedAuthority("revoke_assistant"));
  }

  private JwtRequestPostProcessor driverJwt() {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", driverUid)
                    .claim("roles", List.of("ROLE_DRIVER"))
                    .subject(driverEmail))
        .authorities(
            new SimpleGrantedAuthority("ROLE_DRIVER"),
            new SimpleGrantedAuthority("create_assistant_invite"),
            new SimpleGrantedAuthority("cancel_assistant_invite"),
            new SimpleGrantedAuthority("list_assistants"),
            new SimpleGrantedAuthority("pause_assistant"),
            new SimpleGrantedAuthority("resume_assistant"),
            new SimpleGrantedAuthority("revoke_assistant"));
  }

  private JwtRequestPostProcessor otherDriverJwt() {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", otherDriverUid)
                    .claim("roles", List.of("ROLE_DRIVER"))
                    .subject(otherDriverEmail))
        .authorities(
            new SimpleGrantedAuthority("ROLE_DRIVER"),
            new SimpleGrantedAuthority("create_assistant_invite"),
            new SimpleGrantedAuthority("cancel_assistant_invite"),
            new SimpleGrantedAuthority("list_assistants"),
            new SimpleGrantedAuthority("pause_assistant"),
            new SimpleGrantedAuthority("resume_assistant"),
            new SimpleGrantedAuthority("revoke_assistant"));
  }

  private UserModel createUser(UserType type, String name, String email, String document) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private DriverModel createDriver(UserModel user) {
    DriverModel driverModel = new DriverModel();
    driverModel.setUser(user);
    driverModel.setDisplayName(user.getName() + " Vans");
    return drivers.save(driverModel);
  }

  private AssistantModel createAssistant(String email, String document) {
    UserModel user = createUser(UserType.ASSISTANT, "Assistant", email, document);
    AssistantModel assistant = new AssistantModel();
    assistant.setUser(user);
    return assistants.save(assistant);
  }

  private AssistantModel createLinkedAssistant(
      String email, String document, AssistantStatus status) {
    AssistantModel assistant = createAssistant(email, document);
    assistant.setDriver(driver);
    assistant.setStatus(status);
    assistant.setActivatedAt(Instant.now());
    return assistants.save(assistant);
  }

  private AssistantInviteModel saveInvite(
      DriverModel inviteDriver, AssistantModel assistant, Instant expiresAt) {
    AssistantInviteModel invite = new AssistantInviteModel();
    invite.setDriver(inviteDriver);
    invite.setAssistant(assistant);
    invite.setExpiresAt(expiresAt);
    return invites.save(invite);
  }

  private AssistantInviteModel saveOverdueInvite(AssistantModel assistant) {
    assistant.setStatus(AssistantStatus.PENDING);
    assistants.save(assistant);
    return saveInvite(driver, assistant, Instant.now().minus(1, ChronoUnit.HOURS));
  }

  private void assertPendingInviteRoutesAnswerExpired(AssistantModel assistant) throws Exception {
    for (MockHttpServletRequestBuilder request :
        List.of(
            get("/api/assistants/me/invite"),
            post("/api/assistants/me/invite/accept"),
            post("/api/assistants/me/invite/reject"))) {
      mockMvc
          .perform(request.with(assistantJwt(assistant.getUser())))
          .andExpect(status().isGone())
          .andExpect(jsonPath("$.code").value("assistant.invite.expired"));
    }
  }

  private void acceptedInvite(DriverModel inviteDriver, AssistantModel assistant) {
    AssistantInviteModel invite = saveInvite(inviteDriver, assistant, Instant.now());
    invite.setStatus(AssistantInviteStatus.ACCEPTED);
    invite.setRespondedAt(Instant.now());
    invites.save(invite);
  }

  private VehicleModel saveVehicle(DriverModel owner, String plate, String model) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(owner);
    vehicle.setPlate(plate);
    vehicle.setBrand("Brand");
    vehicle.setModel(model);
    vehicle.setManufactureYear(2020);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }
}
