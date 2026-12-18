package br.com.vanep.address.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class AddressRepositoryTest {

  @Autowired private AddressRepository repository;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;
  @Autowired private EntityManager entityManager;

  private CityModel city;

  @BeforeEach
  void setUp() {
    CountryModel country = new CountryModel();
    country.setName("Brasil");
    country.setIsoCode("BR");
    country.setPhoneCode("+55");
    country.setCurrency("BRL");
    country = countries.save(country);

    StateModel state = new StateModel();
    state.setName("São Paulo");
    state.setUf("SP");
    state.setCountry(country);
    state = states.save(state);

    CityModel newCity = new CityModel();
    newCity.setState(state);
    newCity.setName("Campinas");
    city = cities.save(newCity);
  }

  private AddressModel newAddress(String street, String number) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setZipCode("13015904");
    address.setStreet(street);
    address.setNumber(number);
    return address;
  }

  @Test
  void persistsNeighborhoodOnAddress() {
    AddressModel address = newAddress("Quadra 1 Conjunto A", "10");
    address.setNeighborhood("Asa Sul");
    AddressModel saved = repository.saveAndFlush(address);

    entityManager.clear();

    AddressModel loaded = repository.findById(saved.getId()).orElseThrow();

    assertThat(loaded.getNeighborhood()).isEqualTo("Asa Sul");
    assertThat(loaded.getStreet()).isEqualTo("Quadra 1 Conjunto A");
  }

  @Test
  void generatesTokenOnPersistAndFindsByToken() {
    AddressModel saved = repository.save(newAddress("Rua Barão de Jaguara", "1481"));

    assertThat(saved.getToken()).isNotBlank();
    assertThat(repository.findByToken(saved.getToken())).isPresent();
  }

  @Test
  void softDeletedAddressIsAbsentFromDefaultQueries() {
    AddressModel saved = repository.save(newAddress("Rua Removida", "10"));

    repository.delete(saved);

    assertThat(repository.findByToken(saved.getToken())).isEmpty();
    assertThat(repository.findAll()).isEmpty();
  }

  @Test
  void findWithCityByIdInLoadsActiveAddressesWithTheirCityStateAndCountry() {
    CityModel otherCity = new CityModel();
    otherCity.setState(city.getState());
    otherCity.setName("Valinhos");
    otherCity = cities.save(otherCity);

    AddressModel first = repository.saveAndFlush(newAddress("Rua Um", "1"));
    AddressModel second = newAddress("Rua Dois", "2");
    second.setCity(otherCity);
    second = repository.saveAndFlush(second);
    AddressModel removed = repository.saveAndFlush(newAddress("Rua Removida", "3"));
    repository.delete(removed);
    repository.flush();
    entityManager.clear();

    var found =
        repository.findWithCityByIdIn(List.of(first.getId(), second.getId(), removed.getId()));

    assertThat(found)
        .extracting(
            address -> address.getId(),
            address -> address.getCity().getName(),
            address -> address.getCity().getState().getUf(),
            address -> address.getCity().getState().getCountry().getIsoCode())
        .containsExactlyInAnyOrder(
            tuple(first.getId(), "Campinas", "SP", "BR"),
            tuple(second.getId(), "Valinhos", "SP", "BR"));
  }
}
