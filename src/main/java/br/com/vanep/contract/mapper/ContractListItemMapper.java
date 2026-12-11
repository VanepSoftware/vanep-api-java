package br.com.vanep.contract.mapper;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractListItemDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ContractListItemMapper {

  private final ContractDocumentMapper documentMapper;

  public ContractListItemMapper(ContractDocumentMapper documentMapper) {
    this.documentMapper = documentMapper;
  }

  public ContractListItemDTO toListItem(
      ContractModel contract,
      List<String> dependentNames,
      @Nullable ContractDocumentModel document) {
    ClientDriverModel link = contract.getClientDriver();
    return new ContractListItemDTO(
        contract.getToken(),
        contract.getStatus(),
        link.getClient().getUser().getName(),
        link.getDriver().getUser().getName(),
        dependentNames,
        contract.getStartsOn(),
        contract.getEndsOn(),
        document == null
            ? null
            : documentMapper.toMeSignatureResponse(document, contract.getStatus()),
        closedAt(contract, document));
  }

  // The last activity stands in for the closing moment until the contract records its own.
  @Nullable Instant closedAt(ContractModel contract, @Nullable ContractDocumentModel document) {
    if (!ContractMeGroup.CLOSED.contains(contract.getStatus())) {
      return null;
    }
    return ContractMapper.lastActivityAt(
        contract.getUpdatedAt(), document == null ? null : document.getUpdatedAt());
  }
}
