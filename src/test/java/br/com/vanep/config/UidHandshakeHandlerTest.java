package br.com.vanep.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.socket.WebSocketHandler;

class UidHandshakeHandlerTest {

  private final UidHandshakeHandler handler = new UidHandshakeHandler();
  private final ServerHttpRequest request = mock(ServerHttpRequest.class);
  private final WebSocketHandler socketHandler = mock(WebSocketHandler.class);

  @Test
  void namesThePrincipalAfterTheUidClaimKeepingTheTokenAndAuthorities() {
    Jwt jwt = jwt(Map.of("sub", "subject-1", "uid", "user-token-1"));
    JwtAuthenticationToken original =
        new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("list_conversations")));
    when(request.getPrincipal()).thenReturn(original);

    Principal principal = handler.determineUser(request, socketHandler, Map.of());

    assertThat(principal.getName()).isEqualTo("user-token-1");
    assertThat(principal)
        .isInstanceOfSatisfying(
            JwtAuthenticationToken.class,
            renamed -> {
              assertThat(renamed.getToken()).isSameAs(jwt);
              assertThat(renamed.getAuthorities())
                  .containsExactlyElementsOf(original.getAuthorities());
            });
  }

  @Test
  void leavesTheSessionAnonymousWhenTheTokenHasNoUid() {
    when(request.getPrincipal())
        .thenReturn(new JwtAuthenticationToken(jwt(Map.of("sub", "subject-1"))));

    assertThat(handler.determineUser(request, socketHandler, Map.of())).isNull();
  }

  @Test
  void leavesTheSessionAnonymousWhenThePrincipalIsNotAJwt() {
    when(request.getPrincipal()).thenReturn(new TestingAuthenticationToken("x", "n/a"));

    assertThat(handler.determineUser(request, socketHandler, Map.of())).isNull();
  }

  private Jwt jwt(Map<String, Object> claims) {
    return new Jwt(
        "token", Instant.now(), Instant.now().plusSeconds(300), Map.of("alg", "RS256"), claims);
  }
}
