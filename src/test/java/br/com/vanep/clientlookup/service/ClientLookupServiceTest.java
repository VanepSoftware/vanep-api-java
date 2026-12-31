package br.com.vanep.clientlookup.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientlookup.ClientLookupTestSupport;
import br.com.vanep.clientlookup.dto.ClientSearchRequestDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryDependentDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.shared.SqlStatementCounter;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ClientLookupServiceTest extends ClientLookupTestSupport {

  @Autowired private ClientLookupService service;
  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void rowCarriesDependentsCityAndContractState() {
    ClientModel helena = saveCompleteClient("Helena Costa");
    saveDependent(helena, "Helena Costa", dependent -> dependent.setSelf(true));

    ClientSummaryResponseDTO row = search().getFirst();

    assertThat(row.token()).isEqualTo(helena.getToken());
    assertThat(row.name()).isEqualTo("Helena Costa");
    assertThat(row.email()).isEqualTo(helena.getUser().getEmail());
    assertThat(row.dependents())
        .containsExactly(
            new ClientSummaryDependentDTO("Pedro", false),
            new ClientSummaryDependentDTO("Helena Costa", true));
    assertThat(row.cityName()).isEqualTo("Brasília");
    assertThat(row.stateUf()).isEqualTo("DF");
    assertThat(row.contractState()).isEqualTo(ClientContractState.CONTRACTED);
    assertThat(row.createdAt()).isNotNull();
  }

  @Test
  void rowOfAClientWithNothingYet() {
    saveClient("Diego Ramos");

    ClientSummaryResponseDTO row = search().getFirst();

    assertThat(row.dependents()).isEmpty();
    assertThat(row.cityName()).isNull();
    assertThat(row.stateUf()).isNull();
    assertThat(row.contractState()).isEqualTo(ClientContractState.NONE);
  }

  @Test
  void statementsDoNotGrowWithTheRows() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    saveCompleteClient("Cliente 0");
    long one = counter.countStatements(() -> assertThat(search()).hasSize(1));
    saveCompleteClient("Cliente 1");
    saveCompleteClient("Cliente 2");
    saveCompleteClient("Cliente 3");

    long four = counter.countStatements(() -> assertThat(search()).hasSize(4));

    assertThat(one).isPositive();
    assertThat(four).isEqualTo(one);
  }

  private ClientModel saveCompleteClient(String name) {
    ClientModel client =
        saveClient(
            name, user -> user.setAddressId(saveAddress("Brasília", "Águas Claras").getId()));
    saveDependent(client, "Pedro");
    saveContract(saveLink(client, saveDriver("Marcos")), ContractStatus.ACTIVE);
    return client;
  }

  private List<ClientSummaryResponseDTO> search() {
    return service.search(new ClientSearchRequestDTO(0, 20, null, null, null)).getContent();
  }
}
