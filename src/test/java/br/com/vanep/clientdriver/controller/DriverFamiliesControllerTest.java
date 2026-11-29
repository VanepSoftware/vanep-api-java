package br.com.vanep.clientdriver.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
class DriverFamiliesControllerTest {
  private static final String FAMILIES = "/api/drivers/me/families";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private DriverRepository drivers;
  @Autowired private ClientRepository clients;
  @Autowired private ClientDriverRepository links;

  private MockMvc mockMvc;
  private DriverModel driver;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    driver = saveDriver("driver@vanep.com", "66666666666");
  }

  @Test
  void requiresAuthentication() throws Exception {
    mockMvc.perform(get(FAMILIES)).andExpect(status().isUnauthorized());
  }

  @Test
  void answersZeroWhenNoFamilyJoined() throws Exception {
    mockMvc
        .perform(get(FAMILIES).with(callerJwt(driver.getUser().getToken(), "ROLE_DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));
  }

  @Test
  void countsOnlyActiveLinksOfTheCaller() throws Exception {
    link(saveClient("a@vanep.com", "11111111111"), driver, RelationshipStatus.ACTIVE);
    link(saveClient("b@vanep.com", "22222222222"), driver, RelationshipStatus.ACTIVE);
    link(saveClient("c@vanep.com", "33333333333"), driver, RelationshipStatus.PENDING);
    link(saveClient("d@vanep.com", "44444444444"), driver, RelationshipStatus.INACTIVE);
    DriverModel other = saveDriver("other@vanep.com", "77777777777");
    link(saveClient("e@vanep.com", "55555555555"), other, RelationshipStatus.ACTIVE);

    mockMvc
        .perform(get(FAMILIES).with(callerJwt(driver.getUser().getToken(), "ROLE_DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(2));
  }

  @Test
  void forbidsAClient() throws Exception {
    String clientUid = saveClient("f@vanep.com", "88888888888").getUser().getToken();

    mockMvc
        .perform(get(FAMILIES).with(callerJwt(clientUid, "ROLE_CLIENT")))
        .andExpect(status().isForbidden());
  }

  private void link(ClientModel client, DriverModel target, RelationshipStatus status) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(target);
    link.setOrigin(LinkOrigin.DRIVER_INVITE);
    link.setStatus(status);
    links.save(link);
  }

  private JwtRequestPostProcessor callerJwt(String uid, String role) {
    return jwt()
        .jwt(t -> t.claim("uid", uid).claim("roles", List.of(role)))
        .authorities(new SimpleGrantedAuthority(role));
  }

  private DriverModel saveDriver(String email, String document) {
    DriverModel model = new DriverModel();
    model.setUser(saveUser(UserType.DRIVER, email, document));
    model.setBasePrice(BigDecimal.valueOf(320));
    model.setApprovalStatus(DriverApprovalStatus.APPROVED);
    return drivers.save(model);
  }

  private ClientModel saveClient(String email, String document) {
    ClientModel model = new ClientModel();
    model.setUser(saveUser(UserType.CLIENT, email, document));
    return clients.save(model);
  }

  private UserModel saveUser(UserType type, String email, String document) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName("User");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }
}
