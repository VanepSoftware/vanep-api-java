package br.com.vanep.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractDependentNameDTO;
import br.com.vanep.contract.dto.ContractListItemDTO;
import br.com.vanep.contract.dto.ContractMeCountsResponseDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.mapper.ContractListItemMapper;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractMeFilter;
import br.com.vanep.contract.repository.ContractMeQueryRepository;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class ContractMeServiceTest {

  private static final Instant SENT_AT = Instant.parse("2030-03-01T10:00:00Z");
  private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);

  @Mock private UserService users;
  @Mock private ContractMeQueryRepository queries;
  @Mock private ContractItemRepository items;
  @Mock private ContractDocumentService documents;

  private ContractMeService service;
  private UserModel clientUser;
  private UserModel driverUser;
  private ClientDriverModel link;

  @BeforeEach
  void setUp() {
    service =
        new ContractMeService(
            users,
            queries,
            items,
            documents,
            new ContractListItemMapper(
                new ContractDocumentMapper(new SignatureDeadlinePolicy(Duration.ofHours(48)))));
    clientUser = user(UserType.CLIENT, 1L, "client-uid", "Maria Souza");
    driverUser = user(UserType.DRIVER, 2L, "driver-uid", "Carlos Lima");
    ClientModel client = new ClientModel();
    client.setUser(clientUser);
    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
  }

  @ParameterizedTest
  @EnumSource(
      value = UserType.class,
      names = {"ASSISTANT", "ADMIN"})
  void anAccountThatIsNotAPartyOfContractsIsRefusedBeforeAnyQuery(UserType type) {
    when(users.requireByToken("uid")).thenReturn(user(type, 9L, "uid", "Someone"));

    assertThatThrownBy(() -> service.findPage("uid", ContractMeGroup.PENDING, null, FIRST_PAGE))
        .isInstanceOfSatisfying(ApiProblemException.class, this::assertNotPartyRole);
    assertThatThrownBy(() -> service.count("uid"))
        .isInstanceOfSatisfying(ApiProblemException.class, this::assertNotPartyRole);
    verifyNoInteractions(queries, items, documents);
  }

  private void assertNotPartyRole(ApiProblemException error) {
    assertThat(error.getStatusCode().value()).isEqualTo(403);
    assertThat(error.getCode()).isEqualTo("contract.me.not_party_role");
  }

  @Test
  void aClientAsksForItsOwnContractsOfTheGroupWithTheSearchText() {
    when(users.requireByToken("client-uid")).thenReturn(clientUser);
    when(queries.findPage(any(), any())).thenReturn(Page.empty());

    service.findPage("client-uid", ContractMeGroup.ACTIVE, "joão", FIRST_PAGE);

    verify(queries)
        .findPage(
            argThat(
                (ContractMeFilter filter) ->
                    filter.party().type() == UserType.CLIENT
                        && filter.party().userId().equals(1L)
                        && filter.group() == ContractMeGroup.ACTIVE
                        && "joão".equals(filter.text())),
            argThat(pageable -> pageable.equals(FIRST_PAGE)));
  }

  @Test
  void aDriverAsksForItsOwnContracts() {
    when(users.requireByToken("driver-uid")).thenReturn(driverUser);
    when(queries.findPage(any(), any())).thenReturn(Page.empty());

    service.findPage("driver-uid", ContractMeGroup.CLOSED, null, FIRST_PAGE);

    verify(queries)
        .findPage(
            argThat(
                (ContractMeFilter filter) ->
                    filter.party().type() == UserType.DRIVER
                        && filter.party().userId().equals(2L)
                        && filter.group() == ContractMeGroup.CLOSED
                        && filter.text() == null),
            any());
  }

  @Test
  void anEmptyPageLoadsNeitherItemsNorDocuments() {
    when(users.requireByToken("client-uid")).thenReturn(clientUser);
    when(queries.findPage(any(), any())).thenReturn(Page.empty());

    Page<ContractListItemDTO> page =
        service.findPage("client-uid", ContractMeGroup.PENDING, null, FIRST_PAGE);

    assertThat(page.getContent()).isEmpty();
    verifyNoInteractions(items, documents);
  }

  @Test
  void listsEachContractWithTheDependentNamesInItemOrderAndItsSignatureInBatch() {
    ContractModel first = contract(10L, "first", ContractStatus.AWAITING_SIGNATURES);
    ContractModel second = contract(11L, "second", ContractStatus.AWAITING_SIGNATURES);
    ContractModel third = contract(12L, "third", ContractStatus.AWAITING_SIGNATURES);
    ContractDocumentModel awaitingClient = document(10L);
    awaitingClient.setSignatureSentAt(SENT_AT);
    when(users.requireByToken("client-uid")).thenReturn(clientUser);
    when(queries.findPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(first, second, third), FIRST_PAGE, 3));
    when(items.findDependentNamesByContractIdIn(List.of(10L, 11L, 12L)))
        .thenReturn(
            List.of(
                new ContractDependentNameDTO(10L, "Lucas"),
                new ContractDependentNameDTO(11L, "Ana"),
                new ContractDependentNameDTO(10L, "Bia")));
    when(documents.findByContractIdIn(List.of(10L, 11L, 12L)))
        .thenReturn(Map.of(10L, awaitingClient));

    Page<ContractListItemDTO> page =
        service.findPage("client-uid", ContractMeGroup.PENDING, null, FIRST_PAGE);

    assertThat(page.getTotalElements()).isEqualTo(3);
    assertThat(page.getContent())
        .extracting(ContractListItemDTO::token, ContractListItemDTO::dependentNames)
        .containsExactly(
            tuple("first", List.of("Lucas", "Bia")),
            tuple("second", List.of("Ana")),
            tuple("third", List.of()));
    ContractListItemDTO withDocument = page.getContent().getFirst();
    assertThat(withDocument.clientName()).isEqualTo("Maria Souza");
    assertThat(withDocument.driverName()).isEqualTo("Carlos Lima");
    assertThat(withDocument.signature().status()).isEqualTo(SignatureStatus.AWAITING_CLIENT);
    assertThat(withDocument.signature().deadlineAt()).isEqualTo(SENT_AT.plus(Duration.ofHours(48)));
    assertThat(withDocument.signature().cancelReason()).isNull();
    assertThat(page.getContent().get(1).signature()).isNull();
  }

  @Test
  void onlyClosedContractsCarryTheirLastActivityAsClosedAt() {
    Instant contractUpdatedAt = Instant.parse("2030-04-01T10:00:00Z");
    Instant documentUpdatedAt = Instant.parse("2030-05-01T10:00:00Z");
    for (ContractStatus status : ContractStatus.values()) {
      if (status == ContractStatus.SUPERSEDED) {
        continue;
      }
      ContractModel contract = contract(10L, "token", status);
      contract.setUpdatedAt(contractUpdatedAt);
      ContractDocumentModel document = document(10L);
      document.setUpdatedAt(documentUpdatedAt);
      when(users.requireByToken("client-uid")).thenReturn(clientUser);
      when(queries.findPage(any(), any()))
          .thenReturn(new PageImpl<>(List.of(contract), FIRST_PAGE, 1));
      when(items.findDependentNamesByContractIdIn(any())).thenReturn(List.of());
      when(documents.findByContractIdIn(any())).thenReturn(Map.of(10L, document));

      ContractListItemDTO item =
          service
              .findPage("client-uid", ContractMeGroup.CLOSED, null, FIRST_PAGE)
              .getContent()
              .getFirst();

      assertThat(item.closedAt())
          .as("closedAt of %s", status)
          .isEqualTo(ContractMeGroup.CLOSED.contains(status) ? documentUpdatedAt : null);
    }
  }

  @Test
  void closedAtFallsBackToTheContractUpdateWithoutDocument() {
    Instant contractUpdatedAt = Instant.parse("2030-04-01T10:00:00Z");
    ContractModel cancelled = contract(10L, "token", ContractStatus.CANCELLED);
    cancelled.setUpdatedAt(contractUpdatedAt);
    when(users.requireByToken("client-uid")).thenReturn(clientUser);
    when(queries.findPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(cancelled), FIRST_PAGE, 1));
    when(items.findDependentNamesByContractIdIn(any())).thenReturn(List.of());
    when(documents.findByContractIdIn(any())).thenReturn(Map.of());

    ContractListItemDTO item =
        service
            .findPage("client-uid", ContractMeGroup.CLOSED, null, FIRST_PAGE)
            .getContent()
            .getFirst();

    assertThat(item.closedAt()).isEqualTo(contractUpdatedAt);
    assertThat(item.signature()).isNull();
  }

  @Test
  void countsAddTheStatusesOfEachGroup() {
    when(users.requireByToken("driver-uid")).thenReturn(driverUser);
    when(queries.countByStatus(any()))
        .thenReturn(
            Map.of(
                ContractStatus.AWAITING_SIGNATURES, 2L,
                ContractStatus.SIGNED, 1L,
                ContractStatus.ACTIVE, 4L,
                ContractStatus.SUSPENDED, 1L,
                ContractStatus.ENDED, 3L,
                ContractStatus.TERMINATED, 1L,
                ContractStatus.CANCELLED, 2L));

    ContractMeCountsResponseDTO counts = service.count("driver-uid");

    assertThat(counts).isEqualTo(new ContractMeCountsResponseDTO(2, 6, 6));
  }

  @Test
  void countsAreZeroWithoutContracts() {
    when(users.requireByToken("client-uid")).thenReturn(clientUser);
    when(queries.countByStatus(any())).thenReturn(Map.of());

    assertThat(service.count("client-uid")).isEqualTo(new ContractMeCountsResponseDTO(0, 0, 0));
  }

  private ContractModel contract(Long id, String token, ContractStatus status) {
    ContractModel contract = new ContractModel();
    contract.setId(id);
    contract.setToken(token);
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(LocalDate.of(2030, 2, 1));
    contract.setEndsOn(LocalDate.of(2030, 12, 15));
    contract.setUpdatedAt(Instant.parse("2030-02-01T10:00:00Z"));
    return contract;
  }

  private ContractDocumentModel document(Long contractId) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contractId);
    return document;
  }

  private UserModel user(UserType type, Long id, String token, String name) {
    UserModel user = new UserModel();
    user.setId(id);
    user.setToken(token);
    user.setType(type);
    user.setName(name);
    return user;
  }
}
