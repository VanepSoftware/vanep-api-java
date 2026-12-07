package br.com.vanep.config;

import java.security.Principal;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

// Spring resolves /user/... destinations by Principal.getName(), which a JWT token reports as
// `sub`; the rest of the API, and the publisher, identify the user by the `uid` claim.
@Component
public class UidHandshakeHandler extends DefaultHandshakeHandler {

  @Override
  protected @Nullable Principal determineUser(
      ServerHttpRequest request, WebSocketHandler wsHandler, Map<String, Object> attributes) {
    if (!(request.getPrincipal() instanceof JwtAuthenticationToken authentication)) {
      return null;
    }
    Jwt jwt = authentication.getToken();
    String uid = jwt.getClaimAsString("uid");
    if (uid == null) {
      return null;
    }
    return new JwtAuthenticationToken(jwt, authentication.getAuthorities(), uid);
  }
}
