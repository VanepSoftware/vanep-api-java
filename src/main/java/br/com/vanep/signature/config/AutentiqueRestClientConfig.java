package br.com.vanep.signature.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class AutentiqueRestClientConfig {

  @Bean
  public RestClient autentiqueRestClient(
      @Value("${vanep.signature.autentique.api-url}") String apiUrl,
      @Value("${vanep.signature.autentique.api-token}") String apiToken,
      @Value("${vanep.signature.autentique.connect-timeout-seconds}") long connectTimeoutSeconds,
      @Value("${vanep.signature.autentique.read-timeout-seconds}") long readTimeoutSeconds) {
    return RestClient.builder()
        .baseUrl(apiUrl)
        .requestFactory(createRequestFactory(connectTimeoutSeconds, readTimeoutSeconds))
        .defaultHeaders(headers -> headers.setBearerAuth(apiToken))
        .build();
  }

  // The final files open by their link alone, so the API token is never sent with them.
  @Bean
  public RestClient autentiqueFileRestClient(
      @Value("${vanep.signature.autentique.connect-timeout-seconds}") long connectTimeoutSeconds,
      @Value("${vanep.signature.autentique.read-timeout-seconds}") long readTimeoutSeconds) {
    return RestClient.builder()
        .requestFactory(createRequestFactory(connectTimeoutSeconds, readTimeoutSeconds))
        .build();
  }

  ClientHttpRequestFactory createRequestFactory(
      long connectTimeoutSeconds, long readTimeoutSeconds) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
    requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
    return requestFactory;
  }
}
