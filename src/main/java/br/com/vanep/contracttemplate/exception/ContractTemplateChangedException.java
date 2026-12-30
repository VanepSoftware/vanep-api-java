package br.com.vanep.contracttemplate.exception;

import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import java.io.Serial;

public class ContractTemplateChangedException extends IllegalStateException {

  @Serial private static final long serialVersionUID = 1L;

  public ContractTemplateChangedException(ContractTemplateType contractType, int version) {
    super("Contract template %s v%d was edited after publication".formatted(contractType, version));
  }
}
