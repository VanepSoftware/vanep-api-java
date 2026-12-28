package br.com.vanep.clientrating.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.clientdriver.service.LinkRatingEligibilityPolicy;
import br.com.vanep.clientrating.dto.ClientRatingCreateRequestDTO;
import br.com.vanep.clientrating.dto.ClientRatingResponseDTO;
import br.com.vanep.clientrating.mapper.ClientRatingMapper;
import br.com.vanep.clientrating.model.ClientRatingModel;
import br.com.vanep.clientrating.repository.ClientRatingRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ClientRatingServiceTest {

  @Mock private ClientRatingRepository clientRatingRepository;
  @Mock private DriverRepository driverRepository;
  @Mock private ClientRepository clientRepository;
  @Mock private ClientDriverRepository linkRepository;
  @Mock private UserService userService;
  @Mock private ClientRatingMapper mapper;
  @Mock private ContractRepository contracts;

  @Captor private ArgumentCaptor<ClientRatingModel> saved;

  private ClientRatingService service;

  @BeforeEach
  void setUp() {
    service =
        new ClientRatingService(
            clientRatingRepository,
            driverRepository,
            clientRepository,
            linkRepository,
            userService,
            mapper,
            new LinkRatingEligibilityPolicy(),
            contracts);
  }

  private DriverModel mockDriver(Long id, Long userId) {
    UserModel user = new UserModel();
    user.setId(userId);
    user.setToken("driver-uid");
    user.setName("Driver Name");
    user.setEmail("driver@vanep.com");

    DriverModel driver = new DriverModel();
    driver.setId(id);
    driver.setToken("driver-token");
    driver.setUser(user);
    driver.setDisplayName(driver.getUser().getName());
    return driver;
  }

  private ClientModel mockClient(Long id, Long userId) {
    UserModel user = new UserModel();
    user.setId(userId);
    user.setName("Client Name");
    user.setEmail("client@vanep.com");

    ClientModel client = new ClientModel();
    client.setId(id);
    client.setToken("client-token");
    client.setUser(user);
    return client;
  }

  private ClientDriverModel mockLink(Long id, ClientModel client, DriverModel driver) {
    ClientDriverModel link = new ClientDriverModel();
    link.setId(id);
    link.setToken("link-token");
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.ACTIVE);
    return link;
  }

  private void givenTheLinkHadContracts(Long linkId, ContractStatus... statuses) {
    when(contracts.findStatusesByClientDriverId(linkId)).thenReturn(List.of(statuses));
  }

  private void givenTheDriverRatesTheClientOfLink(ClientDriverModel link) {
    UserModel caller = link.getDriver().getUser();
    when(userService.requireByToken(caller.getToken())).thenReturn(caller);
    when(driverRepository.findByUserId(caller.getId())).thenReturn(Optional.of(link.getDriver()));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(link.getClient()));
    when(linkRepository.findByPair(1L, 2L)).thenReturn(Optional.of(link));
  }

  @Test
  void createSuccessfully() {
    UserModel caller = new UserModel();
    caller.setId(20L);
    caller.setToken("driver-uid");
    caller.setEmail("driver@vanep.com");

    DriverModel driver = mockDriver(2L, 20L);
    ClientModel client = mockClient(1L, 10L);

    ClientRatingCreateRequestDTO dto =
        new ClientRatingCreateRequestDTO("client-token", BigDecimal.valueOf(5.00), "Great!");
    ClientRatingResponseDTO expectedResponse =
        new ClientRatingResponseDTO(
            "rating-token",
            "driver-token",
            "Driver Name",
            "client-token",
            "Client Name",
            BigDecimal.valueOf(5.00),
            "Great!",
            null,
            null);

    when(userService.requireByToken("driver-uid")).thenReturn(caller);
    when(driverRepository.findByUserId(20L)).thenReturn(Optional.of(driver));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(client));
    when(linkRepository.findByPair(1L, 2L)).thenReturn(Optional.of(mockLink(7L, client, driver)));
    givenTheLinkHadContracts(7L, ContractStatus.ACTIVE);
    when(clientRatingRepository.existsByLinkId(7L)).thenReturn(false);
    when(clientRatingRepository.save(any(ClientRatingModel.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(clientRatingRepository.calculateAverageRatingForClient(1L))
        .thenReturn(Optional.of(BigDecimal.valueOf(5.00)));
    when(mapper.toResponse(any())).thenReturn(expectedResponse);

    ClientRatingResponseDTO response = service.create(dto, "driver-uid");

    assertThat(response).isEqualTo(expectedResponse);
    verify(clientRepository).save(client);
  }

  @Test
  void createThrowsBadRequestWhenSelfRating() {
    UserModel caller = new UserModel();
    caller.setId(10L);
    caller.setToken("client-uid");
    caller.setEmail("client@vanep.com");

    DriverModel driver = mockDriver(2L, 10L);
    ClientModel client = mockClient(1L, 10L); // same user ID!

    ClientRatingCreateRequestDTO dto =
        new ClientRatingCreateRequestDTO("client-token", BigDecimal.valueOf(5.00), "Self");

    when(userService.requireByToken("client-uid")).thenReturn(caller);
    when(driverRepository.findByUserId(10L)).thenReturn(Optional.of(driver));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(client));

    assertThatThrownBy(() -> service.create(dto, "client-uid"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(ex.getCode()).isEqualTo("client_rating.cannot_rate_self");
            });
  }

  @Test
  void createThrowsConflictWhenDuplicate() {
    UserModel caller = new UserModel();
    caller.setId(20L);
    caller.setToken("driver-uid");
    caller.setEmail("driver@vanep.com");

    DriverModel driver = mockDriver(2L, 20L);
    ClientModel client = mockClient(1L, 10L);

    ClientRatingCreateRequestDTO dto =
        new ClientRatingCreateRequestDTO("client-token", BigDecimal.valueOf(5.00), "Again");

    when(userService.requireByToken("driver-uid")).thenReturn(caller);
    when(driverRepository.findByUserId(20L)).thenReturn(Optional.of(driver));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(client));
    when(linkRepository.findByPair(1L, 2L)).thenReturn(Optional.of(mockLink(7L, client, driver)));
    givenTheLinkHadContracts(7L, ContractStatus.ACTIVE);
    when(clientRatingRepository.existsByLinkId(7L)).thenReturn(true);

    assertThatThrownBy(() -> service.create(dto, "driver-uid"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(ex.getCode()).isEqualTo("client_rating.duplicate");
            });
  }

  @Test
  void findAllReturnsPagedList() {
    ClientRatingModel rating = new ClientRatingModel();
    ClientRatingResponseDTO response =
        new ClientRatingResponseDTO(
            "tok", "dtok", "DName", "ctok", "CName", BigDecimal.valueOf(4.5), "Good", null, null);

    when(clientRatingRepository.findPage(any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(rating)));
    when(mapper.toResponse(rating)).thenReturn(response);

    var result = service.findAll(null, Pageable.unpaged());

    assertThat(result.getContent()).containsExactly(response);
  }

  @Test
  void findAllFilteredByClientToken() {
    ClientRatingModel rating = new ClientRatingModel();
    ClientRatingResponseDTO response =
        new ClientRatingResponseDTO(
            "tok", "dtok", "DName", "ctok", "CName", BigDecimal.valueOf(4.5), "Good", null, null);

    when(clientRatingRepository.findByClientToken("ctok", Pageable.unpaged()))
        .thenReturn(new PageImpl<>(List.of(rating)));
    when(mapper.toResponse(rating)).thenReturn(response);

    var result = service.findAll("ctok", Pageable.unpaged());

    assertThat(result.getContent()).containsExactly(response);
  }

  @Test
  void findByTokenReturnsResponse() {
    ClientRatingModel rating = new ClientRatingModel();
    ClientRatingResponseDTO response =
        new ClientRatingResponseDTO(
            "tok", "dtok", "DName", "ctok", "CName", BigDecimal.valueOf(4.5), "Good", null, null);

    when(clientRatingRepository.findByToken("tok")).thenReturn(Optional.of(rating));
    when(mapper.toResponse(rating)).thenReturn(response);

    assertThat(service.findByToken("tok")).isEqualTo(response);
  }

  @Test
  void deleteRemovesRatingAndRecalculatesAverage() {
    ClientModel client = mockClient(1L, 10L);
    ClientRatingModel ratingModel = new ClientRatingModel();
    ratingModel.setLink(mockLink(7L, client, mockDriver(2L, 20L)));

    when(clientRatingRepository.findByToken("tok")).thenReturn(Optional.of(ratingModel));
    when(clientRatingRepository.calculateAverageRatingForClient(1L))
        .thenReturn(Optional.of(BigDecimal.valueOf(5.00)));

    service.delete("tok");

    verify(clientRatingRepository).delete(ratingModel);
    verify(clientRepository).save(client);
  }

  @Test
  void deletingTheLastRatingLeavesTheClientWithoutARating() {
    ClientModel client = mockClient(1L, 10L);
    client.setRating(BigDecimal.valueOf(4.00));
    ClientRatingModel ratingModel = new ClientRatingModel();
    ratingModel.setLink(mockLink(7L, client, mockDriver(2L, 20L)));

    when(clientRatingRepository.findByToken("tok")).thenReturn(Optional.of(ratingModel));
    when(clientRatingRepository.calculateAverageRatingForClient(1L)).thenReturn(Optional.empty());

    service.delete("tok");

    assertThat(client.getRating()).isNull();
    verify(clientRepository).save(client);
  }

  @Test
  void ratingHangsOnTheLinkAndNotOnThePair() {
    UserModel caller = new UserModel();
    caller.setId(20L);
    caller.setToken("driver-uid");
    caller.setEmail("driver@vanep.com");

    DriverModel driver = mockDriver(2L, 20L);
    ClientModel client = mockClient(1L, 10L);
    ClientDriverModel link = mockLink(7L, client, driver);

    when(userService.requireByToken("driver-uid")).thenReturn(caller);
    when(driverRepository.findByUserId(20L)).thenReturn(Optional.of(driver));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(client));
    when(linkRepository.findByPair(1L, 2L)).thenReturn(Optional.of(link));
    givenTheLinkHadContracts(7L, ContractStatus.ACTIVE);
    when(clientRatingRepository.existsByLinkId(7L)).thenReturn(false);
    when(clientRatingRepository.save(any(ClientRatingModel.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(clientRatingRepository.calculateAverageRatingForClient(1L))
        .thenReturn(Optional.of(BigDecimal.valueOf(5.00)));
    when(mapper.toResponse(any()))
        .thenReturn(
            new ClientRatingResponseDTO(
                "tok",
                "dtok",
                "DName",
                "ctok",
                "CName",
                BigDecimal.valueOf(5.0),
                "ok",
                null,
                null));

    service.create(
        new ClientRatingCreateRequestDTO("client-token", BigDecimal.valueOf(5.00), "ok"),
        "driver-uid");

    verify(clientRatingRepository).save(saved.capture());
    assertThat(saved.getValue().getLink()).isSameAs(link);
    assertThat(saved.getValue().getLink().getClient()).isSameAs(client);
    assertThat(saved.getValue().getLink().getDriver()).isSameAs(driver);
  }

  @Test
  void createThrowsNotFoundWhenThereIsNoLink() {
    UserModel caller = new UserModel();
    caller.setId(20L);
    caller.setToken("driver-uid");
    caller.setEmail("driver@vanep.com");

    DriverModel driver = mockDriver(2L, 20L);
    ClientModel client = mockClient(1L, 10L);

    when(userService.requireByToken("driver-uid")).thenReturn(caller);
    when(driverRepository.findByUserId(20L)).thenReturn(Optional.of(driver));
    when(clientRepository.findByToken("client-token")).thenReturn(Optional.of(client));
    when(linkRepository.findByPair(1L, 2L)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.create(
                    new ClientRatingCreateRequestDTO(
                        "client-token", BigDecimal.valueOf(5.00), "Nice"),
                    "driver-uid"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
              assertThat(ex.getCode()).isEqualTo("client_rating.link.not_found");
            });

    verify(clientRatingRepository, never()).save(any());
  }

  @Test
  void createAcceptsAnInactiveLinkWhoseContractEnded() {
    ClientDriverModel link = mockLink(7L, mockClient(1L, 10L), mockDriver(2L, 20L));
    link.setStatus(RelationshipStatus.INACTIVE);
    givenTheDriverRatesTheClientOfLink(link);
    givenTheLinkHadContracts(7L, ContractStatus.ENDED);
    when(clientRatingRepository.existsByLinkId(7L)).thenReturn(false);
    when(clientRatingRepository.save(any(ClientRatingModel.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(clientRatingRepository.calculateAverageRatingForClient(1L))
        .thenReturn(Optional.of(BigDecimal.valueOf(4.00)));

    service.create(
        new ClientRatingCreateRequestDTO("client-token", BigDecimal.valueOf(4.00), "ok"),
        "driver-uid");

    verify(clientRatingRepository).save(saved.capture());
    assertThat(saved.getValue().getLink()).isSameAs(link);
  }

  @Test
  void createRefusesALinkWithoutContract() {
    ClientDriverModel link = mockLink(7L, mockClient(1L, 10L), mockDriver(2L, 20L));
    link.setStatus(RelationshipStatus.PENDING);
    givenTheDriverRatesTheClientOfLink(link);
    givenTheLinkHadContracts(7L);

    assertThatThrownBy(
            () ->
                service.create(
                    new ClientRatingCreateRequestDTO(
                        "client-token", BigDecimal.valueOf(5.00), "Nice"),
                    "driver-uid"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(ex.getCode()).isEqualTo("client_rating.link.never_contracted");
            });

    verify(clientRatingRepository, never()).save(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      names = {"AWAITING_SIGNATURES", "SIGNED", "CANCELLED"})
  void createRefusesALinkWhoseContractNeverReachedActive(ContractStatus contractStatus) {
    ClientDriverModel link = mockLink(7L, mockClient(1L, 10L), mockDriver(2L, 20L));
    givenTheDriverRatesTheClientOfLink(link);
    givenTheLinkHadContracts(7L, contractStatus);

    assertThatThrownBy(
            () ->
                service.create(
                    new ClientRatingCreateRequestDTO(
                        "client-token", BigDecimal.valueOf(5.00), "Nice"),
                    "driver-uid"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            ex -> {
              assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(ex.getCode()).isEqualTo("client_rating.link.never_contracted");
            });

    verify(clientRatingRepository, never()).save(any());
  }
}
