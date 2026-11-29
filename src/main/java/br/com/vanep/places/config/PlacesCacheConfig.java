package br.com.vanep.places.config;

import br.com.vanep.config.CacheConfig;
import br.com.vanep.places.client.PlacesClient;
import br.com.vanep.places.dto.PlaceDetailsResponseDTO;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PlacesCacheConfig {
  @Bean
  public RedisCacheManagerBuilderCustomizer placesDetailsCacheCustomizer(
      @Value("${vanep.google.places.cache-ttl-minutes}") long cacheTtlMinutes) {
    return builder ->
        builder.withCacheConfiguration(
            PlacesClient.DETAILS_CACHE,
            CacheConfig.jsonCacheConfiguration(
                PlaceDetailsResponseDTO.class, Duration.ofMinutes(cacheTtlMinutes)));
  }
}
