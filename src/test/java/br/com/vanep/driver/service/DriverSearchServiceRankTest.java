package br.com.vanep.driver.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.auth.security.RateLimiter;
import br.com.vanep.district.repository.DistrictRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driverservicearea.repository.DriverServiceAreaRepository;
import br.com.vanep.location.service.LocationResolverService;
import br.com.vanep.places.client.PlacesClient;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DriverSearchServiceRankTest {

  private static final int WHOLE_CITY_RANK = Integer.MAX_VALUE;

  @Mock private PlacesClient places;
  @Mock private LocationResolverService resolver;
  @Mock private DriverServiceAreaRepository areas;
  @Mock private DistrictRepository districts;
  @Mock private DriverRepository drivers;
  @Mock private RateLimiter rateLimiter;

  private DriverSearchService service;

  @BeforeEach
  void setUp() {
    service = new DriverSearchService(places, resolver, areas, districts, drivers, rateLimiter);
  }

  @Test
  void areaCoveringTheWholeCityTakesTheWholeCityRank() {
    assertThat(service.rankOf(null, Map.of(10L, 1), false, WHOLE_CITY_RANK))
        .isEqualTo(WHOLE_CITY_RANK);
  }

  @Test
  void anchorOnTheWholeCityRanksEveryDistrictFirst() {
    assertThat(service.rankOf(10L, Map.of(), true, WHOLE_CITY_RANK)).isZero();
  }

  @Test
  void districtRankIsItsDistanceFromTheAnchor() {
    assertThat(service.rankOf(10L, Map.of(10L, 2), false, WHOLE_CITY_RANK)).isEqualTo(2);
  }

  @Test
  void districtOutsideTheAnchorRangeHasNoRankInsteadOfFailing() {
    assertThat(service.rankOf(99L, Map.of(10L, 2), false, WHOLE_CITY_RANK)).isNull();
  }
}
