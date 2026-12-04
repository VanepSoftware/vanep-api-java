package br.com.vanep.contracttemplate.repository;

import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractTemplateRepository extends JpaRepository<ContractTemplateModel, Long> {
  Optional<ContractTemplateModel> findByContractTypeAndStatus(
      ContractTemplateType contractType, ContractTemplateStatus status);
}
