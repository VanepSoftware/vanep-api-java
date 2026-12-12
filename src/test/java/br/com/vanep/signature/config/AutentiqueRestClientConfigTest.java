package br.com.vanep.signature.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.AutentiqueSignatureGateway;
import br.com.vanep.signature.gateway.SignatureRequest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

class AutentiqueRestClientConfigTest {

  private final AutentiqueRestClientConfig config = new AutentiqueRestClientConfig();
  private final List<String> authorizations = Collections.synchronizedList(new ArrayList<>());
  private HttpServer server;
  private String url;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          authorizations.add(
              String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
          exchange.getRequestBody().readAllBytes();
          exchange.sendResponseHeaders(401, -1);
          exchange.close();
        });
    server.start();
    String host = server.getAddress().getAddress().getHostAddress();
    String formattedHost = host.contains(":") ? "[" + host + "]" : host;
    url = "http://" + formattedHost + ":" + server.getAddress().getPort();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  @Test
  void aWrongTokenIsAPermanentFailureOverRealHttp() {
    RestClient api = config.autentiqueRestClient(url, "test-token", 2, 2);
    AutentiqueSignatureGateway gateway =
        new AutentiqueSignatureGateway(
            api, config.autentiqueFileRestClient(2, 2), true, false, false);
    SignatureRequest request =
        new SignatureRequest(
            "token", "Contract token", "Sign", new byte[100_000], List.of(), Instant.now());

    assertThatThrownBy(() -> gateway.create(request))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> assertThat(exception.isPermanent()).isTrue());
    assertThatThrownBy(() -> gateway.find("document"))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> assertThat(exception.isPermanent()).isTrue());
    assertThat(authorizations).containsOnly("Bearer test-token");
  }

  @Test
  void theFileClientNeverCarriesTheToken() {
    RestClient files = config.autentiqueFileRestClient(2, 2);

    assertThatThrownBy(() -> files.get().uri(url).retrieve().toBodilessEntity())
        .isInstanceOf(HttpClientErrorException.Unauthorized.class);
    assertThat(authorizations).containsExactly("null");
  }
}
