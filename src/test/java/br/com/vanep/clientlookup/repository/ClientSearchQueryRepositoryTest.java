package br.com.vanep.clientlookup.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientlookup.ClientLookupTestSupport;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.driver.model.DriverModel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

class ClientSearchQueryRepositoryTest extends ClientLookupTestSupport {

  @Autowired private ClientSearchQueryRepository repository;
  @Autowired private ContractRepository contractRepository;

  @Test
  void listsNewestFirstAndBreaksTiesById() {
    ClientModel first = saveClient("Ana");
    ClientModel second = saveClient("Bia");
    ClientModel newest = saveClient("Caio");
    Instant sameInstant = Instant.parse("2026-12-01T12:00:00Z");
    setCreatedAt(first, sameInstant);
    setCreatedAt(second, sameInstant);
    setCreatedAt(newest, sameInstant.plusSeconds(60));

    assertThat(ids(ClientSearchFilter.none())).containsExactly(id(newest), id(second), id(first));
  }

  @Test
  void pagesAndCountsEveryMatch() {
    for (int i = 0; i < 5; i++) {
      saveClient("Cliente " + i);
    }

    Page<ClientModel> page = repository.findPage(ClientSearchFilter.none(), PageRequest.of(1, 2));

    assertThat(page.getContent()).hasSize(2);
    assertThat(page.getTotalElements()).isEqualTo(5);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "helena",
        "HELÊNA",
        "helena.costa@",
        "pédro",
        "marcos",
        "brasilia",
        "aguas claras",
        "390.533.447-05",
        "39053344705",
        "(61) 99812-3456",
        "998123456",
        "61998123456"
      })
  void findsTheClientByAnythingTheyTellTheSupport(String text) {
    ClientModel helena =
        saveClient(
            "Helena Costa",
            user -> {
              user.setEmail("helena.costa@email.com");
              user.setDocument("39053344705");
              user.setPhone("+55 (61) 99812-3456");
              user.setAddressId(saveAddress("Brasília", "Águas Claras").getId());
            });
    saveDependent(helena, "Pedro Costa");
    saveLink(helena, saveDriver("Márcos Andrade"));
    ClientModel other =
        saveClient(
            "Outra Pessoa",
            user -> {
              user.setPhone("11987650000");
              user.setAddressId(saveAddress("Campinas", "Centro").getId());
            });
    saveDependent(other, "Lia");
    saveLink(other, saveDriver("Rui"));

    assertThat(ids(text(text))).containsExactly(id(helena));
  }

  @ParameterizedTest
  @ValueSource(strings = {"390.533", "%", "_", "9981234", "61 9981-2345x"})
  void doesNotMatchPartOfTheCpfNorWildcardsNorShortNumbers(String text) {
    saveClient(
        "Helena Costa",
        user -> {
          user.setEmail("helena@email.com");
          user.setDocument("39053344705");
          user.setPhone("61998123456");
        });

    assertThat(ids(text(text))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"+55 (61) 99812-3456", "5561998123456"})
  void findsAPhoneStoredWithoutTheCountryCode(String text) {
    ClientModel helena = saveClient("Helena Costa", user -> user.setPhone("61998123456"));

    assertThat(ids(text(text))).containsExactly(id(helena));
  }

  @Test
  void returnsTheClientOnceEvenWithManyMatches() {
    ClientModel client = saveClient("Costa");
    saveDependent(client, "Pedro Costa");
    saveDependent(client, "Sofia Costa");
    saveLink(client, saveDriver("Jorge Costa"));

    Page<ClientModel> page = repository.findPage(text("costa"), PageRequest.of(0, 1));

    assertThat(page.getTotalElements()).isEqualTo(1);
  }

  @ParameterizedTest
  @EnumSource(ClientContractState.class)
  void contractStateFilterAgreesWithTheDerivedState(ClientContractState state) {
    List<ClientModel> everyMix = saveClientsWithEveryPairOfStatuses();

    List<Long> expected =
        everyMix.stream()
            .filter(client -> derivedState(client) == state)
            .map(client -> id(client))
            .toList();

    assertThat(expected).isNotEmpty();
    assertThat(ids(new ClientSearchFilter(null, Set.of(state), null)))
        .containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  void contractStatesJoinWithOr() {
    ClientModel signing = saveClient("Ana");
    saveContract(saveLink(signing, saveDriver("Rui")), ContractStatus.AWAITING_SIGNATURES);
    ClientModel none = saveClient("Bia");
    ClientModel contracted = saveClient("Caio");
    saveContract(saveLink(contracted, saveDriver("Ivo")), ContractStatus.ACTIVE);

    assertThat(
            ids(
                new ClientSearchFilter(
                    null, Set.of(ClientContractState.SIGNING, ClientContractState.NONE), null)))
        .containsExactlyInAnyOrder(id(signing), id(none));
  }

  @Test
  void createdFromIncludesTheInstantAndJoinsTheTextWithAnd() {
    Instant from = Instant.parse("2026-12-25T03:00:00Z");
    ClientModel atTheLimit = saveClient("Ana Lima");
    setCreatedAt(atTheLimit, from);
    ClientModel before = saveClient("Ana Souza");
    setCreatedAt(before, from.minusSeconds(1));
    ClientModel otherName = saveClient("Bia");
    setCreatedAt(otherName, from.plusSeconds(1));

    assertThat(ids(new ClientSearchFilter("ana", Set.of(), from))).containsExactly(id(atTheLimit));
  }

  private List<ClientModel> saveClientsWithEveryPairOfStatuses() {
    List<ClientModel> saved = new ArrayList<>();
    saved.add(saveClient("Sem contrato"));
    ContractStatus[] statuses = ContractStatus.values();
    for (int first = 0; first < statuses.length; first++) {
      for (int second = first; second < statuses.length; second++) {
        ClientModel client = saveClient("Cliente " + first + " " + second);
        saveContract(newLink(client), statuses[first]);
        saveContract(newLink(client), statuses[second]);
        saved.add(client);
      }
    }
    return saved;
  }

  private ClientDriverModel newLink(ClientModel client) {
    DriverModel driver = saveDriver("Motorista");
    return saveLink(client, driver);
  }

  private ClientContractState derivedState(ClientModel client) {
    return ClientContractState.deriveFrom(
        contractRepository.findStatusesByClientIdIn(List.of(id(client))).stream()
            .map(row -> row.status())
            .collect(Collectors.toSet()));
  }

  private ClientSearchFilter text(String text) {
    return new ClientSearchFilter(text, Set.of(), null);
  }

  private List<Long> ids(ClientSearchFilter filter) {
    return repository.findPage(filter, PageRequest.of(0, 100)).getContent().stream()
        .map(client -> id(client))
        .toList();
  }

  private Long id(ClientModel client) {
    return client.getId();
  }
}
