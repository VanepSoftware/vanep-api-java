package br.com.vanep.address.seed;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.school.seed.SchoolSeeder;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PersonalAddressSeeder {

  private static final Logger log = LoggerFactory.getLogger(PersonalAddressSeeder.class);

  private record Home(String email, String street, String number) {}

  private static final List<Home> HOMES =
      List.of(
          new Home("ana.souza@seed.vanep.com.br", "Rua das Acácias", "250"),
          new Home("fernanda.dias@seed.vanep.com.br", "Rua das Palmeiras", "88"),
          new Home("fabio.teixeira@seed.vanep.com.br", "Rua dos Ipês", "48"),
          new Home("gustavo.santos@seed.vanep.com.br", "Avenida Paulista", "1100"),
          new Home("helena.costa@seed.vanep.com.br", "Rua Augusta", "730"),
          new Home("igor.prado@seed.vanep.com.br", "Rua da Consolação", "215"));

  private final UserRepository users;
  private final AddressRepository addresses;
  private final CityRepository cities;

  public PersonalAddressSeeder(
      UserRepository users, AddressRepository addresses, CityRepository cities) {
    this.users = users;
    this.addresses = addresses;
    this.cities = cities;
  }

  public void seed() {
    Optional<CityModel> city = cities.findByIbgeCode(SchoolSeeder.SEED_CITY_IBGE_CODE);
    if (city.isEmpty()) {
      log.info(
          "Seed: personal addresses skipped; city not found (IBGE {}).",
          SchoolSeeder.SEED_CITY_IBGE_CODE);
      return;
    }
    HOMES.forEach(home -> seed(home, city.get()));
  }

  private void seed(Home home, CityModel city) {
    UserModel user = users.findByEmail(home.email()).orElse(null);
    if (user == null || user.getAddressId() != null) {
      return;
    }
    user.setAddressId(addresses.save(addressOf(home, city)).getId());
    users.save(user);
    log.info("Seed: personal address created ({}).", home.email());
  }

  private AddressModel addressOf(Home home, CityModel city) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setZipCode("01001000");
    address.setStreet(home.street());
    address.setNumber(home.number());
    address.setNeighborhood("Centro");
    return address;
  }
}
