package br.com.vanep.config;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.cep.dto.ViaCepResponseDTO;
import br.com.vanep.places.dto.AddressComponentDTO;
import br.com.vanep.places.dto.PlaceDetailsResponseDTO;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

class CacheConfigTest {

  @Test
  void appliesTtlAndVanepPrefix() {
    RedisCacheConfiguration config =
        CacheConfig.jsonCacheConfiguration(ViaCepResponseDTO.class, Duration.ofMinutes(5));

    assertThat(config.getTtlFunction().getTimeToLive("k", "v")).isEqualTo(Duration.ofMinutes(5));
    assertThat(config.getKeyPrefixFor("viacep")).isEqualTo("vanep:cache:viacep::");
    assertThat(config.getAllowCacheNullValues()).isFalse();
  }

  @Test
  void roundTripsViaCepResponseThroughJson() {
    ViaCepResponseDTO original =
        new ViaCepResponseDTO(
            "70040-010", "Quadra SBN Quadra 1", "Asa Norte", "Brasília", "DF", "5300108", null);

    assertThat(roundTrip(ViaCepResponseDTO.class, original)).isEqualTo(original);
  }

  @Test
  void roundTripsPlaceDetailsThroughJson() {
    PlaceDetailsResponseDTO original =
        new PlaceDetailsResponseDTO(
            "place-1",
            "QNL 5, Taguatinga - DF",
            List.of(new AddressComponentDTO("Taguatinga", "Taguatinga", List.of("sublocality"))),
            List.of("route"),
            new PlaceDetailsResponseDTO.DisplayName("QNL 5", "pt-BR"));

    assertThat(roundTrip(PlaceDetailsResponseDTO.class, original)).isEqualTo(original);
  }

  private static <T> Object roundTrip(Class<T> type, T value) {
    var pair =
        CacheConfig.jsonCacheConfiguration(type, Duration.ofMinutes(1)).getValueSerializationPair();
    ByteBuffer bytes = pair.write(value);
    return pair.read(bytes);
  }
}
