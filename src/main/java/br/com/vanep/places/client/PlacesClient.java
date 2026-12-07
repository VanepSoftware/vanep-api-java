package br.com.vanep.places.client;

import br.com.vanep.places.dto.PlaceDetailsResponseDTO;
import br.com.vanep.places.exception.PlaceLookupException;
import br.com.vanep.places.exception.PlaceNotFoundException;
import br.com.vanep.shared.cache.FailSafeCache;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Component
public class PlacesClient {
  private static final Logger log = LoggerFactory.getLogger(PlacesClient.class);

  public static final String DETAILS_CACHE = "places-details";

  static final String FIELD_MASK = "id,formattedAddress,addressComponents,types";

  static final String FIELD_MASK_ID_ONLY = "id";

  static final String FIELD_MASK_WITH_NAME = FIELD_MASK + ",displayName";

  private final RestClient restClient;
  private final FailSafeCache cache;

  public PlacesClient(RestClient placesRestClient, CacheManager cacheManager) {
    this.restClient = placesRestClient;
    this.cache = new FailSafeCache(cacheManager.getCache(DETAILS_CACHE));
  }

  public PlaceDetailsResponseDTO findPlaceDetails(
      @Nullable String placeId, @Nullable String sessionToken) {
    return findPlaceDetails(placeId, sessionToken, FIELD_MASK);
  }

  public PlaceDetailsResponseDTO findPlaceDetails(String placeId) {
    return findPlaceDetails(placeId, null, FIELD_MASK);
  }

  public PlaceDetailsResponseDTO findPlaceDetailsWithName(String placeId, String sessionToken) {
    return findPlaceDetails(placeId, sessionToken, FIELD_MASK_WITH_NAME);
  }

  public void closeAutocompleteSession(String placeId, String sessionToken) {
    if (sessionToken == null || sessionToken.isBlank()) {
      return;
    }
    findPlaceDetails(placeId, sessionToken, FIELD_MASK_ID_ONLY);
  }

  private PlaceDetailsResponseDTO findPlaceDetails(
      @Nullable String placeId, @Nullable String sessionToken, String fieldMask) {
    if (placeId == null || placeId.isBlank()) {
      throw new IllegalArgumentException("placeId não pode ser nulo ou vazio.");
    }

    String cacheKey = fieldMask + "|" + placeId;
    if (hasSession(sessionToken)) {
      PlaceDetailsResponseDTO fresh = fetchFromGoogle(placeId, sessionToken, fieldMask);
      cache.put(cacheKey, fresh);
      return fresh;
    }
    PlaceDetailsResponseDTO cached = cache.find(cacheKey, PlaceDetailsResponseDTO.class);
    if (cached != null) {
      return cached;
    }
    PlaceDetailsResponseDTO fetched = fetchFromGoogle(placeId, null, fieldMask);
    cache.put(cacheKey, fetched);
    return fetched;
  }

  boolean hasSession(@Nullable String sessionToken) {
    return sessionToken != null && !sessionToken.isBlank();
  }

  private PlaceDetailsResponseDTO fetchFromGoogle(
      String placeId, @Nullable String sessionToken, String fieldMask) {
    try {
      PlaceDetailsResponseDTO response =
          restClient
              .get()
              .uri(
                  uriBuilder -> {
                    uriBuilder.path("/v1/places/{placeId}");
                    if (hasSession(sessionToken)) {
                      uriBuilder.queryParam("sessionToken", Objects.requireNonNull(sessionToken));
                    }
                    return uriBuilder.build(placeId);
                  })
              .header("X-Goog-FieldMask", fieldMask)
              .retrieve()
              .onStatus(
                  status -> status.value() == 400 || status.value() == 404,
                  (_, _) -> {
                    throw new PlaceNotFoundException(placeId);
                  })
              .onStatus(
                  status -> status.isError(),
                  (_, clientResponse) -> {
                    log.warn(
                        "Places responded {} for placeId={}",
                        clientResponse.getStatusCode(),
                        placeId);
                    throw new PlaceLookupException();
                  })
              .toEntity(PlaceDetailsResponseDTO.class)
              .getBody();

      if (response == null || response.id() == null) {
        throw new PlaceNotFoundException(placeId);
      }
      return response;
    } catch (PlaceNotFoundException | PlaceLookupException ex) {
      throw ex;
    } catch (ResourceAccessException ex) {
      log.warn("Places request failed for placeId={}: {}", placeId, ex.getMessage());
      throw new PlaceLookupException(ex);
    } catch (RuntimeException ex) {
      log.warn("Unexpected Places failure for placeId={}", placeId, ex);
      throw new PlaceLookupException(ex);
    }
  }
}
