package br.com.vanep.clientlookup;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
public abstract class ClientLookupTestSupport {

  @Autowired protected UserRepository users;
  @Autowired protected ClientRepository clients;
  @Autowired protected DriverRepository drivers;
  @Autowired protected ClientDriverRepository links;
  @Autowired protected DependentRepository dependents;
  @Autowired protected ContractRepository contracts;
  @Autowired protected CountryRepository countries;
  @Autowired protected StateRepository states;
  @Autowired protected CityRepository cities;
  @Autowired protected AddressRepository addresses;
  @Autowired protected JdbcTemplate jdbc;

  protected StateModel state;
  private int sequence;

  @BeforeEach
  void createState() {
    CountryModel country = new CountryModel();
    country.setName("Brasil");
    country.setIsoCode("BR");
    country.setPhoneCode("+55");
    country.setCurrency("BRL");
    country.setLocale("pt-BR");
    state = new StateModel();
    state.setName("Distrito Federal");
    state.setUf("DF");
    state.setCountry(countries.save(country));
    state = states.save(state);
  }

  protected ClientModel saveClient(String name) {
    return saveClient(name, user -> {});
  }

  protected ClientModel saveClient(String name, Consumer<UserModel> customizer) {
    ClientModel client = new ClientModel();
    client.setUser(saveUser(UserType.CLIENT, name, customizer));
    return clients.save(client);
  }

  protected DriverModel saveDriver(String name) {
    DriverModel driver = new DriverModel();
    driver.setUser(saveUser(UserType.DRIVER, name, user -> {}));
    driver.setDisplayName(name);
    return drivers.save(driver);
  }

  protected UserModel saveUser(UserType type, String name, Consumer<UserModel> customizer) {
    int number = sequence++;
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail("user" + number + "@vanep.com");
    user.setDocument(String.format("%011d", 30_000_000_000L + number));
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    customizer.accept(user);
    return users.save(user);
  }

  protected DependentModel saveDependent(ClientModel client, String name) {
    return saveDependent(client, name, dependent -> {});
  }

  protected DependentModel saveDependent(
      ClientModel client, String name, Consumer<DependentModel> customizer) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    customizer.accept(dependent);
    return dependents.save(dependent);
  }

  protected ClientDriverModel saveLink(ClientModel client, DriverModel driver) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(link);
  }

  protected ContractModel saveContract(ClientDriverModel link, ContractStatus status) {
    LocalDate startsOn = LocalDate.of(2030, 2, 1).plusDays(sequence++);
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(startsOn.plusMonths(10));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    return contracts.save(contract);
  }

  protected AddressModel saveAddress(String cityName, String neighborhood) {
    CityModel city = new CityModel();
    city.setState(state);
    city.setName(cityName);
    AddressModel address = new AddressModel();
    address.setCity(cities.save(city));
    address.setZipCode("71900000");
    address.setStreet("Rua 12 Norte");
    address.setNumber("4");
    address.setNeighborhood(neighborhood);
    return addresses.save(address);
  }

  protected void setCreatedAt(ClientModel client, Instant createdAt) {
    jdbc.update(
        "update client set created_at = ? where id = ?", Timestamp.from(createdAt), client.getId());
  }
}
