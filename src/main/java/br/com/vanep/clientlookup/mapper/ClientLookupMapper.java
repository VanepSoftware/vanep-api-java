package br.com.vanep.clientlookup.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientlookup.dto.ClientDetailsContractDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsDependentDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsDriverDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsResponseDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryDependentDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractreadiness.dto.ContractReadinessMissingDTO;
import br.com.vanep.dependent.dto.DependentResponseDTO;
import br.com.vanep.dependent.dto.DependentSchoolDayResponseDTO;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ClientLookupMapper {

  public ClientSummaryResponseDTO toSummary(
      ClientModel client,
      List<DependentModel> dependents,
      @Nullable AddressResponseDTO address,
      ClientContractState contractState) {
    return new ClientSummaryResponseDTO(
        client.getToken(),
        client.getUser().getName(),
        client.getUser().getEmail(),
        dependents.stream()
            .map(
                dependent -> new ClientSummaryDependentDTO(dependent.getName(), dependent.isSelf()))
            .toList(),
        address == null ? null : address.cityName(),
        address == null ? null : address.stateUf(),
        contractState,
        client.getCreatedAt());
  }

  public ClientDetailsResponseDTO toDetails(
      ClientModel client,
      @Nullable AddressResponseDTO address,
      List<ContractReadinessMissingDTO> missing,
      List<ClientDetailsDependentDTO> dependents,
      List<ClientDetailsContractDTO> contracts,
      List<ClientDetailsDriverDTO> drivers) {
    UserModel user = client.getUser();
    return new ClientDetailsResponseDTO(
        client.getToken(),
        user.getName(),
        user.getEmail(),
        user.isVerified(),
        user.getPhone(),
        user.getDocument(),
        user.getBirthDate(),
        user.getGender(),
        address,
        user.getLastLoginAt(),
        user.getTermsAcceptedAt(),
        client.getCreatedAt(),
        missing,
        dependents,
        contracts,
        drivers);
  }

  public ClientDetailsDependentDTO toDependentDetails(
      DependentResponseDTO dependent,
      List<DependentSchoolDayResponseDTO> schoolDays,
      ClientContractState contractState) {
    return new ClientDetailsDependentDTO(
        dependent.token(),
        dependent.name(),
        dependent.isSelf(),
        dependent.birthDate(),
        dependent.gender(),
        dependent.document(),
        dependent.phone(),
        dependent.email(),
        dependent.school(),
        dependent.address(),
        schoolDays,
        contractState);
  }

  public ClientDetailsContractDTO toContractDetails(
      ContractModel contract,
      List<String> dependentNames,
      @Nullable ContractDocumentModel document) {
    DriverModel driver = contract.getClientDriver().getDriver();
    return new ClientDetailsContractDTO(
        contract.getToken(),
        dependentNames,
        driver.getToken(),
        driver.getUser().getName(),
        contract.getStartsOn(),
        contract.getEndsOn(),
        ContractSituation.deriveFrom(contract.getStatus(), document));
  }

  public ClientDetailsDriverDTO toDriverDetails(ClientDriverModel link) {
    return new ClientDetailsDriverDTO(
        link.getDriver().getToken(),
        link.getDriver().getUser().getName(),
        link.getStatus(),
        link.getOrigin(),
        link.getBlockedAt(),
        link.getCreatedAt());
  }
}
