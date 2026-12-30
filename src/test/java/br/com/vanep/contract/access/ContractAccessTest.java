package br.com.vanep.contract.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.clientdriver.access.ClientDriverAccess;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

@ExtendWith(MockitoExtension.class)
class ContractAccessTest {

  private static final Authentication CALLER =
      CallerJwt.authenticationOf(UserType.CLIENT, "client-uid");
  private static final Authentication ADMIN =
      CallerJwt.authenticationOf(UserType.ADMIN, "admin-uid");

  @FunctionalInterface
  interface Rule {
    boolean allows(ContractAccess access, String token, Authentication caller);
  }

  @Mock private ContractRepository contracts;
  @Mock private ClientDriverAccess links;

  @InjectMocks private ContractAccess access;

  @BeforeEach
  void setUp() {
    lenient()
        .when(contracts.findClientDriverTokenByToken("contract"))
        .thenReturn(Optional.of("link"));
  }

  static Stream<Arguments> rules() {
    return Stream.of(
        Arguments.of("show", (Rule) ContractAccess::show),
        Arguments.of("showSignatureLink", (Rule) ContractAccess::showSignatureLink),
        Arguments.of("refuse", (Rule) ContractAccess::refuse),
        Arguments.of("showCredentials", (Rule) ContractAccess::showCredentials));
  }

  static Stream<Arguments> partyOnlyRules() {
    return rules().filter(rule -> !"show".equals(rule.get()[0]));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void thePartiesOfTheLinkAreAllowed(String name, Rule rule) {
    when(links.isParty("link", CALLER)).thenReturn(true);

    assertThat(rule.allows(access, "contract", CALLER)).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void someoneOutsideTheLinkIsRefused(String name, Rule rule) {
    when(links.isParty(eq("link"), any())).thenReturn(false);

    assertThat(rule.allows(access, "contract", CALLER)).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void anUnknownContractIsRefused(String name, Rule rule) {
    when(contracts.findClientDriverTokenByToken("missing")).thenReturn(Optional.empty());

    assertThat(rule.allows(access, "missing", CALLER)).isFalse();
    verifyNoInteractions(links);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("partyOnlyRules")
  void anAdminNeverActsAsAParty(String name, Rule rule) {
    assertThat(rule.allows(access, "contract", ADMIN)).isFalse();
  }

  @Test
  void anAdminSeesAnyContractWithoutALookup() {
    assertThat(access.show("contract", ADMIN)).isTrue();
    verifyNoInteractions(contracts, links);
  }
}
