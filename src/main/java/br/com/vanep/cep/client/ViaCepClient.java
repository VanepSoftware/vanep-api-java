package br.com.vanep.cep.client;

import br.com.vanep.cep.dto.ViaCepResponseDTO;
import br.com.vanep.cep.exception.ViaCepLookupException;
import br.com.vanep.cep.exception.ViaCepNotFoundException;
import br.com.vanep.shared.cache.FailSafeCache;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Component
public class ViaCepClient {
  public static final String CACHE = "viacep";

  private final RestClient restClient;
  private final FailSafeCache cache;

  public ViaCepClient(
      @Qualifier("viaCepRestClient") RestClient viaCepRestClient, CacheManager cacheManager) {
    this.restClient = viaCepRestClient;
    this.cache = new FailSafeCache(cacheManager.getCache(CACHE));
  }

  public ViaCepResponseDTO findByCep(String cep) {
    ViaCepResponseDTO cached = cache.find(cep, ViaCepResponseDTO.class);
    if (cached != null) {
      return cached;
    }
    ViaCepResponseDTO fetched = fetchFromViaCep(cep);
    cache.put(cep, fetched);
    return fetched;
  }

  private ViaCepResponseDTO fetchFromViaCep(String cep) {
    try {
      ViaCepResponseDTO response =
          restClient
              .get()
              .uri("/ws/{cep}/json/", cep)
              .retrieve()
              .onStatus(
                  status -> status.isError(),
                  (_, clientResponse) -> {
                    throw new ViaCepLookupException(
                        "ViaCEP responded " + clientResponse.getStatusCode() + ".");
                  })
              .toEntity(ViaCepResponseDTO.class)
              .getBody();

      if (response == null || response.isError()) {
        throw new ViaCepNotFoundException(cep);
      }
      return response;
    } catch (ViaCepNotFoundException | ViaCepLookupException ex) {
      throw ex;
    } catch (ResourceAccessException ex) {
      throw new ViaCepLookupException("Failed to reach ViaCEP.", ex);
    } catch (RuntimeException ex) {
      throw new ViaCepLookupException("Unexpected ViaCEP response.", ex);
    }
  }
}
