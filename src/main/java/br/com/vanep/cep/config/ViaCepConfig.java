package br.com.vanep.cep.config;

import br.com.vanep.auth.security.RateLimiter;
import br.com.vanep.cep.client.ViaCepClient;
import br.com.vanep.cep.dto.ViaCepResponseDTO;
import br.com.vanep.config.CacheConfig;
import br.com.vanep.shared.store.CounterStore;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class ViaCepConfig {
  @Bean
  public RestClient viaCepRestClient(
      @Value("${vanep.viacep.base-url}") String baseUrl,
      @Value("${vanep.viacep.connect-timeout-seconds}") long connectTimeoutSeconds,
      @Value("${vanep.viacep.read-timeout-seconds}") long readTimeoutSeconds) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
    requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));

    return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
  }

  @Bean
  public RedisCacheManagerBuilderCustomizer viaCepCacheCustomizer(
      @Value("${vanep.viacep.cache-ttl-minutes}") long cacheTtlMinutes) {
    return builder ->
        builder.withCacheConfiguration(
            ViaCepClient.CACHE,
            CacheConfig.jsonCacheConfiguration(
                ViaCepResponseDTO.class, Duration.ofMinutes(cacheTtlMinutes)));
  }

  @Bean("viaCepRateLimiter")
  public RateLimiter viaCepRateLimiter(
      CounterStore counters,
      @Value("${vanep.viacep.rate-limit.enabled:true}") boolean enabled,
      @Value("${vanep.viacep.rate-limit.capacity:20}") int capacity,
      @Value("${vanep.viacep.rate-limit.window-seconds:60}") long windowSeconds) {
    return new RateLimiter(counters, "viacep", enabled, capacity, windowSeconds);
  }
}
