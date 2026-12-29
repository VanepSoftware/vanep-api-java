package br.com.vanep.featureflag.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.featureflag.enums.SampleFeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.togglz.core.manager.EnumBasedFeatureProvider;
import org.togglz.core.spi.FeatureProvider;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "management.endpoints.web.exposure.include=*")
@Sql(
    statements = "delete from feature_flag",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class FeatureFlagControllerTest {

  @TestConfiguration
  static class SampleFlags {
    @Bean
    @Primary
    FeatureProvider sampleFeatureProvider() {
      return new EnumBasedFeatureProvider().addFeatureEnum(SampleFeatureFlag.class);
    }
  }

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private FeatureFlagService service;
  @Autowired private PlatformTransactionManager transactionManager;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private JwtRequestPostProcessor caller(String uid, String... authorities) {
    return jwt()
        .jwt(token -> token.claim("uid", uid))
        .authorities(
            Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new)
                .toArray(SimpleGrantedAuthority[]::new));
  }

  private ResultActions update(String name, String body) throws Exception {
    return mockMvc.perform(
        put("/api/feature-flags/settings/{name}", name)
            .with(caller("admin-uid", "update_feature_flag"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions readFlags(String uid) throws Exception {
    return mockMvc.perform(get("/api/feature-flags").with(caller(uid))).andExpect(status().isOk());
  }

  @Test
  void everyFlagStartsOff() throws Exception {
    readFlags("client-uid")
        .andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false))
        .andExpect(jsonPath("$.flags.SHARED_ROUTE").value(false));
  }

  @Test
  void readingTheFlagsRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/feature-flags")).andExpect(status().isUnauthorized());
  }

  @Test
  void anEnabledFlagIsOnForEveryoneAndLeavesTheOthersOff() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":true}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("NEW_CHECKLIST"))
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.percentage").value(nullValue()))
        .andExpect(jsonPath("$.userTokens").value(empty()));

    readFlags("client-uid")
        .andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(true))
        .andExpect(jsonPath("$.flags.SHARED_ROUTE").value(false));
  }

  @Test
  void aFlagCanBeTurnedOffAgain() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":true}").andExpect(status().isOk());
    update("NEW_CHECKLIST", "{\"enabled\":false}").andExpect(status().isOk());

    readFlags("client-uid").andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false));
  }

  @Test
  void turningAFlagOffKeepsItsRolloutRule() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":false,\"userTokens\":[\"beta-uid\"]}")
        .andExpect(status().isOk());
    update("SHARED_ROUTE", "{\"enabled\":false,\"percentage\":100}").andExpect(status().isOk());

    mockMvc
        .perform(get("/api/feature-flags/settings").with(caller("admin-uid", "list_feature_flags")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].enabled").value(false))
        .andExpect(jsonPath("$[0].userTokens").value(contains("beta-uid")))
        .andExpect(jsonPath("$[1].enabled").value(false))
        .andExpect(jsonPath("$[1].percentage").value(100));
    readFlags("beta-uid")
        .andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false))
        .andExpect(jsonPath("$.flags.SHARED_ROUTE").value(false));
  }

  @Test
  void aRepeatedUserIsStoredOnce() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":true,\"userTokens\":[\"b-uid\",\"a-uid\",\"b-uid\"]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userTokens").value(contains("b-uid", "a-uid")));
  }

  @Test
  void aUserListTurnsTheFlagOnOnlyForThoseUsers() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":true,\"userTokens\":[\"beta-uid\",\"other-uid\"]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userTokens").value(contains("beta-uid", "other-uid")));

    readFlags("beta-uid").andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(true));
    readFlags("client-uid").andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false));
  }

  @Test
  void aPercentageIsStoredAndListed() throws Exception {
    update("SHARED_ROUTE", "{\"enabled\":true,\"percentage\":25}").andExpect(status().isOk());

    mockMvc
        .perform(get("/api/feature-flags/settings").with(caller("admin-uid", "list_feature_flags")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(hasSize(2)))
        .andExpect(jsonPath("$[0].enabled").value(false))
        .andExpect(jsonPath("$[1].name").value("SHARED_ROUTE"))
        .andExpect(jsonPath("$[1].enabled").value(true))
        .andExpect(jsonPath("$[1].percentage").value(25));
  }

  @Test
  void fullPercentageReachesEveryCaller() throws Exception {
    update("SHARED_ROUTE", "{\"enabled\":true,\"percentage\":100}").andExpect(status().isOk());

    readFlags("client-uid").andExpect(jsonPath("$.flags.SHARED_ROUTE").value(true));
  }

  @Test
  void settingsRequireTheirOwnPermissions() throws Exception {
    mockMvc
        .perform(
            get("/api/feature-flags/settings").with(caller("client-uid", "update_feature_flag")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            put("/api/feature-flags/settings/NEW_CHECKLIST")
                .with(caller("client-uid", "list_feature_flags"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void settingsRequireAuthentication() throws Exception {
    mockMvc.perform(get("/api/feature-flags/settings")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            put("/api/feature-flags/settings/NEW_CHECKLIST")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void anUnknownFlagIsNotFound() throws Exception {
    update("MISSING", "{\"enabled\":true}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("feature_flag.not_found"));
  }

  @Test
  void percentageAndUsersTogetherAreRejected() throws Exception {
    update("NEW_CHECKLIST", "{\"enabled\":true,\"percentage\":10,\"userTokens\":[\"beta-uid\"]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("feature_flag.rollout.conflict"));
  }

  private void expectInvalid(String body, String code) throws Exception {
    update("NEW_CHECKLIST", body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.errors[0].code").value(code));
  }

  @Test
  void invalidValuesAreRejected() throws Exception {
    expectInvalid("{}", "feature_flag.enabled.required");
    expectInvalid("{\"enabled\":true,\"percentage\":0}", "feature_flag.percentage.invalid");
    expectInvalid("{\"enabled\":true,\"percentage\":101}", "feature_flag.percentage.invalid");
    expectInvalid(
        "{\"enabled\":true,\"userTokens\":[\"a,b\"]}", "feature_flag.user_tokens.invalid");
    expectInvalid("{\"enabled\":true,\"userTokens\":[null]}", "feature_flag.user_tokens.invalid");
  }

  @Test
  void moreThanAHundredUsersAreRejected() throws Exception {
    String tokens =
        IntStream.rangeClosed(1, 101)
            .mapToObj(index -> "\"uid-" + index + "\"")
            .collect(Collectors.joining(","));

    expectInvalid(
        "{\"enabled\":true,\"userTokens\":[" + tokens + "]}", "feature_flag.user_tokens.too_many");
  }

  @Test
  void anEmptyUserListIsRejectedInsteadOfReachingEveryone() throws Exception {
    expectInvalid("{\"enabled\":true,\"userTokens\":[]}", "feature_flag.user_tokens.empty");

    readFlags("beta-uid").andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false));
  }

  @Test
  void anUnknownFieldIsRejectedInsteadOfReachingEveryone() throws Exception {
    for (String body :
        List.of(
            "{\"enabled\":true,\"percentge\":10}",
            "{\"strategyId\":\"gradual\",\"enabled\":true}",
            "{\"enabled\":true,\"strategyId\":null}")) {
      update("NEW_CHECKLIST", body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("request.body_unreadable"));
    }

    readFlags("beta-uid").andExpect(jsonPath("$.flags.NEW_CHECKLIST").value(false));
  }

  @Test
  void theTogglzActuatorEndpointIsOffEvenWhenEveryEndpointIsExposed() throws Exception {
    mockMvc
        .perform(get("/actuator/metrics").with(caller("admin-uid", "ROLE_ADMIN")))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/actuator/togglz").with(caller("admin-uid", "ROLE_ADMIN")))
        .andExpect(status().isNotFound());
  }

  @Test
  void aFlagCannotBeReadInsideATransaction() {
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);

    assertThatThrownBy(() -> transaction.executeWithoutResult(tx -> service.isEnabled(null)))
        .isInstanceOf(IllegalTransactionStateException.class);
    assertThatThrownBy(
            () -> transaction.executeWithoutResult(tx -> service.isEnabledFor(null, "driver-uid")))
        .isInstanceOf(IllegalTransactionStateException.class);
    assertThatThrownBy(() -> transaction.executeWithoutResult(tx -> service.requireEnabled(null)))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  void theTableRejectsAStrategyThatDoesNotExist() {
    String insert =
        "insert into feature_flag (feature_name, feature_enabled, strategy_id) values (?, 1, ?)";

    assertThatThrownBy(() -> jdbcTemplate.update(insert, "NEW_CHECKLIST", "gradul"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(jdbcTemplate.update(insert, "NEW_CHECKLIST", "gradual")).isOne();
  }
}
