package br.com.vanep.contracttemplate.exception;

import br.com.vanep.contracttemplate.enums.ContractTemplateType;

public class ContractTemplateChangedException extends IllegalStateException {

  public ContractTemplateChangedException(ContractTemplateType contractType, int version) {
    super("Contract template %s v%d was edited after publication".formatted(contractType, version));
  }
}
