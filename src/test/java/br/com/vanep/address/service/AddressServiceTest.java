package br.com.vanep.address.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.address.dto.AddressRequestDTO;
import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.dto.DependentAddressRequestDTO;
import br.com.vanep.address.mapper.AddressMapper;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.places.dto.PlaceDetailsResponseDTO;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {
  @Mock private AddressRepository addressRepository;
  @Mock private AddressPlaceResolverService placeResolver;
  @Mock private AddressCatalogResolverService catalogResolver;
  @Mock private AddressMapper mapper;
  @Mock private DependentRepository dependents;
  @Mock private SchoolRepository schools;

  private AddressService service;

  @BeforeEach
  void setUp() {
    service =
        new AddressService(
            addressRepository, placeResolver, catalogResolver, mapper, dependents, schools);
    lenient().when(dependents.countByAddressId(anyLong())).thenReturn(0L);
    lenient().when(dependents.countByAddressIdAndIdNot(anyLong(), anyLong())).thenReturn(0L);
    lenient().when(schools.countByAddressId(anyLong())).thenReturn(0L);
    lenient().when(schools.countByAddressIdAndIdNot(anyLong(), anyLong())).thenReturn(0L);
  }

  private CityModel city() {
    CountryModel country = new CountryModel();
    country.setId(100L);
    country.setToken("country-br");
    country.setName("Brasil");

    StateModel state = new StateModel();
    state.setId(1L);
    state.setToken("state-sp");
    state.setUf("SP");
    state.setCountry(country);

    CityModel city = new CityModel();
    city.setId(10L);
    city.setToken("city-campinas");
    city.setName("Campinas");
    city.setState(state);
    return city;
  }

  private AddressModel addressWithToken(String token) {
    AddressModel address = new AddressModel();
    address.setToken(token);
    address.setCity(city());
    address.setZipCode("13015904");
    address.setStreet("Rua Barão de Jaguara");
    address.setNumber("1481");
    return address;
  }

  private SchoolModel schoolInCampinas() {
    SchoolModel school = new SchoolModel();
    school.setId(7L);
    school.setCity(city());
    return school;
  }

  private PlaceDetailsResponseDTO schoolPlace() {
    return new PlaceDetailsResponseDTO("school-place", "Rua Barão de Jaguara, 1481", List.of());
  }

  @Test
  void createsTheSchoolAddressFromThePlaceAlreadyFetched() {
    SchoolModel school = schoolInCampinas();
    AddressModel built = addressWithToken("addr-school");
    built.setId(50L);
    when(placeResolver.buildFromPlace(schoolPlace(), school.getCity()))
        .thenReturn(Optional.of(built));
    when(addressRepository.save(built)).thenReturn(built);
    when(schools.attachAddressWhenMissing(7L, 50L)).thenReturn(1);
    when(mapper.toResponse(built)).thenReturn(responseFor("addr-school"));

    assertThat(service.createForSchoolFromPlace(school, schoolPlace()))
        .contains(responseFor("addr-school"));
    verify(addressRepository, never()).delete(any());
  }

  @Test
  void createsNoSchoolAddressFromAPlaceWithoutAStreet() {
    SchoolModel school = schoolInCampinas();
    when(placeResolver.buildFromPlace(schoolPlace(), school.getCity()))
        .thenReturn(Optional.empty());

    assertThat(service.createForSchoolFromPlace(school, schoolPlace())).isEmpty();
    verifyNoInteractions(addressRepository);
    verify(schools, never()).attachAddressWhenMissing(anyLong(), anyLong());
  }

  @Test
  void keepsTheAddressOfTheResolveThatAttachedFirst() {
    SchoolModel school = schoolInCampinas();
    AddressModel built = addressWithToken("addr-late");
    built.setId(51L);
    AddressModel first = addressWithToken("addr-first");
    SchoolModel attached = schoolInCampinas();
    attached.setAddressId(49L);
    when(placeResolver.buildFromPlace(schoolPlace(), school.getCity()))
        .thenReturn(Optional.of(built));
    when(addressRepository.save(built)).thenReturn(built);
    when(schools.attachAddressWhenMissing(7L, 51L)).thenReturn(0);
    when(schools.findById(7L)).thenReturn(Optional.of(attached));
    when(addressRepository.findById(49L)).thenReturn(Optional.of(first));
    when(mapper.toResponse(first)).thenReturn(responseFor("addr-first"));

    assertThat(service.createForSchoolFromPlace(school, schoolPlace()))
        .contains(responseFor("addr-first"));
    verify(addressRepository).delete(built);
  }

  private AddressResponseDTO responseFor(String token) {
    return new AddressResponseDTO(
        token,
        "13015904",
        "Rua Barão de Jaguara",
        "1481",
        null,
        "Centro",
        "city-campinas",
        "Campinas",
        "SP",
        null,
        null,
        true,
        null);
  }

  private DependentAddressRequestDTO catalogRequest() {
    return new DependentAddressRequestDTO(
        "city-campinas", "Rua Barão de Jaguara", "13015904", "1481", null, "Centro");
  }

  private void applyCityInto(String street) {
    org.mockito.BDDMockito.willAnswer(
            inv -> {
              AddressModel address = inv.getArgument(0);
              address.setCity(city());
              address.setStreet(street);
              address.setZipCode(inv.getArgument(3));
              address.setNumber(inv.getArgument(4));
              address.setNeighborhood(inv.getArgument(6));
              return null;
            })
        .given(catalogResolver)
        .applyCity(any(), any(), any(), any(), any(), any(), any());
  }

  private AddressRequestDTO placeRequest(String placeId) {
    return new AddressRequestDTO(placeId, "session-1", "1481", null);
  }

  private AddressRequestDTO amendRequest(String number, String complement) {
    return new AddressRequestDTO(null, null, number, complement);
  }

  private void resolvePlaceInto(String street) {
    org.mockito.BDDMockito.willAnswer(
            inv -> {
              AddressModel address = inv.getArgument(0);
              address.setCity(city());
              address.setStreet(street);
              address.setZipCode("13015904");
              address.setNumber(inv.getArgument(3));
              address.setGooglePlaceId(inv.getArgument(1));
              return null;
            })
        .given(placeResolver)
        .applyPlace(any(), any(), any(), any(), any());
  }

  @Test
  void toResponseOrNullReturnsNullWhenIdIsNull() {
    assertThat(service.toResponseOrNull(null)).isNull();
    verify(addressRepository, never()).findById(anyLong());
  }

  @Test
  void toResponseOrNullReturnsMappedAddress() {
    AddressModel address = addressWithToken("tok");
    address.setId(10L);
    AddressResponseDTO response = responseFor("tok");
    when(addressRepository.findById(10L)).thenReturn(Optional.of(address));
    when(mapper.toResponse(address)).thenReturn(response);

    assertThat(service.toResponseOrNull(10L)).isEqualTo(response);
  }

  @Test
  void toResponsesByIdsReturnsEmptyMapWithoutQueryWhenNoIds() {
    assertThat(service.toResponsesByIds(List.of())).isEmpty();
    assertThat(service.toResponsesByIds(null)).isEmpty();
    assertThat(service.toResponsesByIds(java.util.Collections.singletonList(null))).isEmpty();
    verify(addressRepository, never()).findWithCityByIdIn(any());
  }

  @Test
  void toResponsesByIdsMapsPersistedRowsAndDeduplicatesIds() {
    AddressModel address = addressWithToken("tok");
    address.setId(10L);
    AddressResponseDTO response = responseFor("tok");
    when(addressRepository.findWithCityByIdIn(List.of(10L))).thenReturn(List.of(address));
    when(mapper.toResponse(address)).thenReturn(response);

    Map<Long, AddressResponseDTO> result = service.toResponsesByIds(List.of(10L, 10L));

    assertThat(result).containsEntry(10L, response);
    verify(addressRepository).findWithCityByIdIn(List.of(10L));
  }

  @Test
  void upsertForDependentCreatesAndLinksWhenOwnerHasNone() {
    DependentModel dependent = dependentWithId(2L);
    AddressResponseDTO response = responseFor("dep-tok");
    when(dependents.findById(2L)).thenReturn(Optional.of(dependent));
    applyCityInto("Rua Barão de Jaguara");
    when(addressRepository.save(any(AddressModel.class)))
        .thenAnswer(
            inv -> {
              AddressModel saved = inv.getArgument(0);
              saved.setId(20L);
              saved.setToken("dep-tok");
              return saved;
            });
    when(mapper.toResponse(any(AddressModel.class))).thenReturn(response);

    AddressResponseDTO result = service.upsertForDependent(2L, catalogRequest());

    assertThat(result).isEqualTo(response);
    assertThat(dependent.getAddressId()).isEqualTo(20L);
    verify(dependents).save(dependent);
    verify(catalogResolver)
        .applyCity(
            any(AddressModel.class),
            org.mockito.ArgumentMatchers.eq("city-campinas"),
            org.mockito.ArgumentMatchers.eq("Rua Barão de Jaguara"),
            org.mockito.ArgumentMatchers.eq("13015904"),
            org.mockito.ArgumentMatchers.eq("1481"),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.eq("Centro"));
    verifyNoInteractions(placeResolver);
  }

  @Test
  void upsertForSchoolCreatesAndLinksWhenOwnerHasNone() {
    SchoolModel school = schoolWithId(3L);
    AddressResponseDTO response = responseFor("sch-tok");
    when(schools.findById(3L)).thenReturn(Optional.of(school));
    resolvePlaceInto("Rua Barão de Jaguara");
    when(addressRepository.save(any(AddressModel.class)))
        .thenAnswer(
            inv -> {
              AddressModel saved = inv.getArgument(0);
              saved.setId(30L);
              saved.setToken("sch-tok");
              return saved;
            });
    when(mapper.toResponse(any(AddressModel.class))).thenReturn(response);

    AddressResponseDTO result = service.upsertForSchool(3L, placeRequest("place-campinas"));

    assertThat(result).isEqualTo(response);
    assertThat(school.getAddressId()).isEqualTo(30L);
    assertThat(school.getCity().getToken()).isEqualTo("city-campinas");
    verify(schools).save(school);
  }

  @Test
  void upsertForDependentOverwritesTheSameRowOnResend() {
    DependentModel dependent = dependentWithId(2L);
    dependent.setAddressId(20L);
    AddressModel existing = addressWithToken("dep-tok");
    existing.setId(20L);
    AddressResponseDTO response = responseFor("dep-tok");
    when(dependents.findById(2L)).thenReturn(Optional.of(dependent));
    when(addressRepository.findById(20L)).thenReturn(Optional.of(existing));
    applyCityInto("Avenida Nova");
    when(addressRepository.save(existing)).thenReturn(existing);
    when(mapper.toResponse(existing)).thenReturn(response);

    service.upsertForDependent(2L, catalogRequest());

    assertThat(existing.getStreet()).isEqualTo("Avenida Nova");
    assertThat(existing.getId()).isEqualTo(20L);
    assertThat(dependent.getAddressId()).isEqualTo(20L);
    verify(dependents, never()).save(any());
    verifyNoInteractions(placeResolver);
  }

  @Test
  void upsertForSchoolMovesTheSchoolCityWithANewPlace() {
    SchoolModel school = schoolWithId(3L);
    CityModel sorocaba = new CityModel();
    sorocaba.setId(20L);
    sorocaba.setToken("city-sorocaba");
    school.setCity(sorocaba);
    school.setAddressId(30L);
    AddressModel existing = addressWithToken("sch-tok");
    existing.setId(30L);
    existing.setCity(sorocaba);
    when(schools.findById(3L)).thenReturn(Optional.of(school));
    when(addressRepository.findById(30L)).thenReturn(Optional.of(existing));
    resolvePlaceInto("Rua Barão de Jaguara");
    when(addressRepository.save(existing)).thenReturn(existing);
    when(mapper.toResponse(existing)).thenReturn(responseFor("sch-tok"));

    service.upsertForSchool(3L, placeRequest("place-campinas"));

    assertThat(existing.getCity().getToken()).isEqualTo("city-campinas");
    assertThat(school.getCity().getToken()).isEqualTo("city-campinas");
    verify(schools).save(school);
  }

  @Test
  void upsertForSchoolUpdatesSameRowOnSecondSave() {
    SchoolModel school = schoolWithId(3L);
    school.setCity(city());
    school.setAddressId(30L);
    AddressModel existing = addressWithToken("sch-tok");
    existing.setId(30L);
    AddressResponseDTO response = responseFor("sch-tok");
    when(schools.findById(3L)).thenReturn(Optional.of(school));
    when(addressRepository.findById(30L)).thenReturn(Optional.of(existing));
    resolvePlaceInto("Avenida Nova");
    when(addressRepository.save(existing)).thenReturn(existing);
    when(mapper.toResponse(existing)).thenReturn(response);

    service.upsertForSchool(3L, placeRequest("place-nova"));

    assertThat(existing.getStreet()).isEqualTo("Avenida Nova");
    assertThat(school.getAddressId()).isEqualTo(30L);
    verify(schools, never()).save(any());
  }

  @Test
  void clearForDependentDeletesAddressAndNullsPointer() {
    DependentModel dependent = dependentWithId(2L);
    dependent.setAddressId(20L);
    AddressModel existing = addressWithToken("dep-tok");
    existing.setId(20L);
    when(dependents.findById(2L)).thenReturn(Optional.of(dependent));
    when(addressRepository.findById(20L)).thenReturn(Optional.of(existing));

    service.clearForDependent(2L);

    verify(addressRepository).delete(existing);
    assertThat(dependent.getAddressId()).isNull();
    verify(dependents).save(dependent);
  }

  @Test
  void clearForSchoolDeletesAddressAndNullsPointer() {
    SchoolModel school = schoolWithId(3L);
    school.setAddressId(30L);
    AddressModel existing = addressWithToken("sch-tok");
    existing.setId(30L);
    when(schools.findById(3L)).thenReturn(Optional.of(school));
    when(addressRepository.findById(30L)).thenReturn(Optional.of(existing));

    service.clearForSchool(3L);

    verify(addressRepository).delete(existing);
    assertThat(school.getAddressId()).isNull();
    verify(schools).save(school);
  }

  @Test
  void amendingAnExistingSchoolAddressKeepsTheResolvedPlace() {
    SchoolModel school = schoolWithId(3L);
    school.setAddressId(30L);
    AddressModel existing = addressWithToken("sch-tok");
    existing.setId(30L);
    existing.setGooglePlaceId("place-original");
    AddressResponseDTO response = responseFor("sch-tok");
    when(schools.findById(3L)).thenReturn(Optional.of(school));
    when(addressRepository.findById(30L)).thenReturn(Optional.of(existing));
    when(addressRepository.save(existing)).thenReturn(existing);
    when(mapper.toResponse(existing)).thenReturn(response);

    service.upsertForSchool(3L, amendRequest("340", "Apartamento 22"));

    assertThat(existing.getNumber()).isEqualTo("340");
    assertThat(existing.getComplement()).isEqualTo("Apartamento 22");
    assertThat(existing.getStreet()).isEqualTo("Rua Barão de Jaguara");
    assertThat(existing.getGooglePlaceId()).isEqualTo("place-original");
    assertThat(existing.getCity().getToken()).isEqualTo("city-campinas");
    verifyNoInteractions(placeResolver);
  }

  @Test
  void creatingASchoolAddressWithoutAPlaceIsRejected() {
    SchoolModel school = schoolWithId(3L);
    when(schools.findById(3L)).thenReturn(Optional.of(school));

    assertThatThrownBy(() -> service.upsertForSchool(3L, amendRequest("340", null)))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(ex.getCode()).isEqualTo("address.place_required");
            });

    verify(addressRepository, never()).save(any(AddressModel.class));
    verifyNoInteractions(placeResolver);
  }

  @Test
  void aBlankPlaceIdOnANewAddressIsRejected() {
    SchoolModel school = schoolWithId(3L);
    when(schools.findById(3L)).thenReturn(Optional.of(school));

    assertThatThrownBy(
            () -> service.upsertForSchool(3L, new AddressRequestDTO("   ", null, null, null)))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(ex.getCode()).isEqualTo("address.place_required");
            });

    verify(addressRepository, never()).save(any(AddressModel.class));
  }

  @Test
  void upsertForDependentIsRejectedWhenASchoolOwnsTheSameAddress() {
    DependentModel dependent = dependentWithId(2L);
    dependent.setAddressId(20L);
    when(dependents.findById(2L)).thenReturn(Optional.of(dependent));
    when(schools.countByAddressId(20L)).thenReturn(1L);

    assertThatThrownBy(() -> service.upsertForDependent(2L, catalogRequest()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(ex.getCode()).isEqualTo("address.already_owned");
            });

    verify(addressRepository, never()).save(any(AddressModel.class));
    verifyNoInteractions(catalogResolver);
  }

  @Test
  void upsertForDependentDoesNotPersistWhenTheCityIsUnknown() {
    DependentModel dependent = dependentWithId(2L);
    when(dependents.findById(2L)).thenReturn(Optional.of(dependent));
    org.mockito.BDDMockito.willThrow(ApiProblemException.notFound("city.not_found"))
        .given(catalogResolver)
        .applyCity(any(), any(), any(), any(), any(), any(), any());

    assertThatThrownBy(() -> service.upsertForDependent(2L, catalogRequest()))
        .isInstanceOf(ApiProblemException.class);

    verify(addressRepository, never()).save(any(AddressModel.class));
    verify(dependents, never()).save(any());
  }

  @Test
  void upsertForUnlinkedPassengerCreatesTheAddressAndSetsItOnThePassenger() {
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    applyCityInto("Rua Barão de Jaguara");
    when(addressRepository.save(any(AddressModel.class)))
        .thenAnswer(
            inv -> {
              AddressModel saved = inv.getArgument(0);
              saved.setId(40L);
              return saved;
            });

    service.upsertForUnlinkedPassenger(passenger, catalogRequest());

    assertThat(passenger.getAddress().getId()).isEqualTo(40L);
    assertThat(passenger.getAddress().getStreet()).isEqualTo("Rua Barão de Jaguara");
    verifyNoInteractions(placeResolver);
  }

  @Test
  void upsertForUnlinkedPassengerOverwritesItsOwnAddress() {
    AddressModel existing = addressWithToken("passenger-address");
    existing.setId(40L);
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setAddress(existing);
    when(addressRepository.findById(40L)).thenReturn(Optional.of(existing));
    applyCityInto("Avenida Nova");
    when(addressRepository.save(existing)).thenReturn(existing);

    service.upsertForUnlinkedPassenger(passenger, catalogRequest());

    assertThat(existing.getStreet()).isEqualTo("Avenida Nova");
    assertThat(passenger.getAddress()).isSameAs(existing);
  }

  @Test
  void upsertForUnlinkedPassengerIsRejectedWhenADependentOwnsTheSameAddress() {
    AddressModel existing = addressWithToken("shared-address");
    existing.setId(40L);
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setAddress(existing);
    when(dependents.countByAddressId(40L)).thenReturn(1L);

    assertThatThrownBy(() -> service.upsertForUnlinkedPassenger(passenger, catalogRequest()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(ex.getCode()).isEqualTo("address.already_owned");
            });

    verifyNoInteractions(catalogResolver);
  }

  @Test
  void clearForUnlinkedPassengerSoftDeletesItsAddress() {
    AddressModel existing = addressWithToken("passenger-address");
    existing.setId(40L);
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setAddress(existing);
    when(addressRepository.findById(40L)).thenReturn(Optional.of(existing));

    service.clearForUnlinkedPassenger(passenger);

    verify(addressRepository).delete(existing);
  }

  private DependentModel dependentWithId(Long id) {
    DependentModel dependent = new DependentModel();
    dependent.setId(id);
    dependent.setName("Dependent");
    dependent.setClientId(1L);
    return dependent;
  }

  private SchoolModel schoolWithId(Long id) {
    SchoolModel school = new SchoolModel();
    school.setId(id);
    school.setName("School");
    return school;
  }
}
