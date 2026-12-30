package br.com.vanep.driver.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DriverControllerTest {
  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private DriverRepository drivers;

  private MockMvc mockMvc;

  private String driverToken;
  private String ownerUid;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    UserModel user = new UserModel();
    user.setType(UserType.DRIVER);
    user.setName("Test Driver");
    user.setEmail("driver@vanep.com");
    user.setDocument("66666666666");
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    ownerUid = user.getToken();

    DriverModel driver = new DriverModel();
    driver.setUser(user);
    driver.setDisplayName("Tio Carlos");
    driver.setCnpj("11222333000181");
    driver.setExperienceYears(8);
    driver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    driver = drivers.save(driver);

    driverToken = driver.getToken();
  }

  private JwtRequestPostProcessor adminJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "admin-uid").claim("roles", List.of("ROLE_ADMIN")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"),
            new SimpleGrantedAuthority("list_drivers"),
            new SimpleGrantedAuthority("show_driver"),
            new SimpleGrantedAuthority("update_driver"),
            new SimpleGrantedAuthority("delete_driver"),
            new SimpleGrantedAuthority("restore_driver"));
  }

  private JwtRequestPostProcessor clientJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "client-uid").claim("roles", List.of("ROLE_CLIENT")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_CLIENT"),
            new SimpleGrantedAuthority("list_drivers"),
            new SimpleGrantedAuthority("show_driver"));
  }

  private JwtRequestPostProcessor ownerJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", ownerUid).claim("roles", List.of("ROLE_DRIVER")))
        .authorities(new SimpleGrantedAuthority("ROLE_DRIVER"));
  }

  private JwtRequestPostProcessor otherDriverJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "other-uid").claim("roles", List.of("ROLE_DRIVER")))
        .authorities(new SimpleGrantedAuthority("ROLE_DRIVER"));
  }

  @Test
  void listRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/drivers")).andExpect(status().isUnauthorized());
  }

  @Test
  void listForbidsNonAuthorizedDriver() throws Exception {
    mockMvc.perform(get("/api/drivers").with(ownerJwt())).andExpect(status().isForbidden());
  }

  @Test
  void listReturnsPageForAdmin() throws Exception {
    mockMvc
        .perform(get("/api/drivers").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content[0].token").value(driverToken));
  }

  @Test
  void listReturnsPageForClient() throws Exception {
    mockMvc
        .perform(get("/api/drivers").with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content[0].token").value(driverToken));
  }

  @Test
  void getByTokenRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/drivers/" + driverToken)).andExpect(status().isUnauthorized());
  }

  @Test
  void getByTokenReturns200ForAdmin() throws Exception {
    mockMvc
        .perform(get("/api/drivers/" + driverToken).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken))
        .andExpect(jsonPath("$.name").value("Test Driver"))
        .andExpect(jsonPath("$.displayName").value("Tio Carlos"))
        .andExpect(jsonPath("$.email").value("driver@vanep.com"));
  }

  @Test
  void getByTokenReturns200ForClient() throws Exception {
    mockMvc
        .perform(get("/api/drivers/" + driverToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken))
        .andExpect(jsonPath("$.name").value("Test Driver"))
        .andExpect(jsonPath("$.displayName").value("Tio Carlos"));
  }

  @Test
  void getByTokenReturns200ForOwner() throws Exception {
    mockMvc
        .perform(get("/api/drivers/" + driverToken).with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken))
        .andExpect(jsonPath("$.name").value("Test Driver"))
        .andExpect(jsonPath("$.displayName").value("Tio Carlos"));
  }

  @Test
  void getByTokenForbidsOtherDriver() throws Exception {
    mockMvc
        .perform(get("/api/drivers/" + driverToken).with(otherDriverJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateRequiresAuthentication() throws Exception {
    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void updateReturns200ForOwner() throws Exception {
    String requestBody =
        """
        {
          "displayName": "  Trans Vans  ",
          "bio": "Expert driver",
          "cnpj": "11222333000181",
          "experienceYears": 10,
          "workStartTime": "08:00:00",
          "workEndTime": "18:00:00",
          "workDays": ["Monday", "Wednesday", "Friday"],
          "waitToleranceMinutes": 15,
          "serviceAreas": ["Centro", "Zona Sul"],
          "available": true
        }
        """;

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.displayName").value("Trans Vans"))
        .andExpect(jsonPath("$.photo").doesNotExist())
        .andExpect(jsonPath("$.bio").value("Expert driver"))
        .andExpect(jsonPath("$.basePrice").doesNotExist())
        .andExpect(jsonPath("$.workDays[0]").value("Monday"))
        .andExpect(jsonPath("$.available").value(true));
  }

  @Test
  void updateIgnoresABasePriceSentByAnOutdatedApp() throws Exception {
    String requestBody =
        """
        {
          "displayName": "Trans Vans",
          "bio": "Expert driver",
          "basePrice": 120.50,
          "available": true
        }
        """;

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.bio").value("Expert driver"))
        .andExpect(jsonPath("$.basePrice").doesNotExist());
  }

  @Test
  void updateRefusesToTurnOnAnUnapprovedDriver() throws Exception {
    DriverModel driver = drivers.findByToken(driverToken).orElseThrow();
    driver.setApprovalStatus(DriverApprovalStatus.PENDING);
    driver.setAvailable(false);
    drivers.save(driver);

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "displayName": "Trans Vans",
                      "bio": "Expert driver",
                      "cnpj": "11222333000181",
                      "experienceYears": 10,
                      "workStartTime": "08:00:00",
                      "workEndTime": "18:00:00",
                      "workDays": ["Monday"],
                      "waitToleranceMinutes": 15,
                      "serviceAreas": ["Centro"],
                      "available": true
                    }
                    """))
        .andExpect(status().isUnprocessableContent());
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isFalse();
  }

  @Test
  void updateReturns200ForAdmin() throws Exception {
    String requestBody =
        """
        {
          "displayName": "Trans Vans",
          "available": false
        }
        """;

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(false));
  }

  @Test
  void updateReturns400OnInvalidBody() throws Exception {
    String requestBody =
        """
        {
          "displayName": "Trans Vans",
          "available": null
        }
        """;

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isBadRequest());
  }

  @Test
  void updateRequiresADisplayNameAndKeepsTheStoredOne() throws Exception {
    String stored = drivers.findByToken(driverToken).orElseThrow().getDisplayName();
    for (String body :
        List.of(
            "{\"available\": true}",
            "{\"displayName\": null, \"available\": true}",
            "{\"displayName\": \"   \", \"available\": true}",
            "{\"displayName\": \"" + "a".repeat(256) + "\", \"available\": true}")) {
      mockMvc
          .perform(
              put("/api/drivers/" + driverToken)
                  .with(ownerJwt())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[?(@.field == 'displayName')]").exists());
    }
    assertThat(drivers.findByToken(driverToken).orElseThrow().getDisplayName()).isEqualTo(stored);
  }

  @Test
  void updateForbidsOtherDriver() throws Exception {
    String requestBody =
        """
        {
          "displayName": "Trans Vans",
          "available": true
        }
        """;

    mockMvc
        .perform(
            put("/api/drivers/" + driverToken)
                .with(otherDriverJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isForbidden());
  }

  @Test
  void deleteReturns204ForOwner() throws Exception {
    mockMvc
        .perform(delete("/api/drivers/" + driverToken).with(ownerJwt()))
        .andExpect(status().isNoContent());
  }

  @Test
  void deleteReturns204ForAdmin() throws Exception {
    mockMvc
        .perform(delete("/api/drivers/" + driverToken).with(adminJwt()))
        .andExpect(status().isNoContent());
  }

  @Test
  void deleteForbidsOtherDriver() throws Exception {
    mockMvc
        .perform(delete("/api/drivers/" + driverToken).with(otherDriverJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void restoreReturns200ForAdmin() throws Exception {
    mockMvc
        .perform(delete("/api/drivers/" + driverToken).with(adminJwt()))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(post("/api/drivers/" + driverToken + "/restore").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken));
  }

  @Test
  void restoreForbidsNonAdmin() throws Exception {
    mockMvc
        .perform(post("/api/drivers/" + driverToken + "/restore").with(ownerJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void restoreReturns409WhenAlreadyActive() throws Exception {
    mockMvc
        .perform(post("/api/drivers/" + driverToken + "/restore").with(adminJwt()))
        .andExpect(status().isConflict());
  }

  @Test
  void meRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/drivers/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void meReturns200ForOwner() throws Exception {
    mockMvc
        .perform(get("/api/drivers/me").with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken))
        .andExpect(jsonPath("$.displayName").value("Tio Carlos"))
        .andExpect(jsonPath("$.user.name").value("Test Driver"))
        .andExpect(jsonPath("$.user.email").value("driver@vanep.com"))
        .andExpect(jsonPath("$.user.document").value("66666666666"))
        .andExpect(jsonPath("$.user.type").value("DRIVER"))
        .andExpect(jsonPath("$.bio").doesNotExist())
        .andExpect(jsonPath("$.basePrice").doesNotExist())
        .andExpect(jsonPath("$.ratingCount").value(0))
        .andExpect(jsonPath("$.experienceYears").value(8));
  }

  @Test
  void meReturns403ForClientUid() throws Exception {
    UserModel clientUser = new UserModel();
    clientUser.setType(UserType.CLIENT);
    clientUser.setName("Client");
    clientUser.setEmail("client-me@vanep.com");
    clientUser.setDocument("11111111111");
    clientUser.setVerified(true);
    final String clientUid = users.save(clientUser).getToken();

    mockMvc
        .perform(
            get("/api/drivers/me")
                .with(
                    jwt()
                        .jwt(t -> t.claim("uid", clientUid).claim("roles", List.of("ROLE_CLIENT")))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"))))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateMyAvailabilityRequiresAuthentication() throws Exception {
    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":true}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void updateMyAvailabilityTurnsTheFlagOnAndOffForTheOwner() throws Exception {
    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(driverToken))
        .andExpect(jsonPath("$.available").value(true))
        .andExpect(jsonPath("$.basePrice").doesNotExist());
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isTrue();

    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(false));
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isFalse();
  }

  @Test
  void updateMyAvailabilityRefusesToTurnOnAnUnapprovedDriver() throws Exception {
    DriverModel driver = drivers.findByToken(driverToken).orElseThrow();
    driver.setApprovalStatus(DriverApprovalStatus.PENDING);
    driver.setAvailable(false);
    drivers.save(driver);

    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":true}"))
        .andExpect(status().isUnprocessableContent());
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isFalse();

    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":false}"))
        .andExpect(status().isOk());
  }

  @Test
  void updateMyAvailabilityRejectsAMissingNullOrWronglyTypedFlag() throws Exception {
    for (String body : List.of("{}", "{\"available\":null}", "{\"available\":\"maybe\"}", "{")) {
      mockMvc
          .perform(
              put("/api/drivers/me/availability")
                  .with(ownerJwt())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body))
          .andExpect(status().isBadRequest());
    }
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isFalse();
  }

  @Test
  void updateMyAvailabilityForbidsAClient() throws Exception {
    UserModel clientUser = new UserModel();
    clientUser.setType(UserType.CLIENT);
    clientUser.setName("Client");
    clientUser.setEmail("client-availability@vanep.com");
    clientUser.setDocument("22222222222");
    clientUser.setVerified(true);
    final String clientUid = users.save(clientUser).getToken();

    mockMvc
        .perform(
            put("/api/drivers/me/availability")
                .with(
                    jwt()
                        .jwt(t -> t.claim("uid", clientUid).claim("roles", List.of("ROLE_CLIENT")))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":true}"))
        .andExpect(status().isForbidden());
    assertThat(drivers.findByToken(driverToken).orElseThrow().isAvailable()).isFalse();
  }
}
