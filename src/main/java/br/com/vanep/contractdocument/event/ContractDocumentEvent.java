package br.com.vanep.contractdocument.event;

public sealed interface ContractDocumentEvent {

  record Ready(String contractToken, boolean recoveredFromFailure, boolean late)
      implements ContractDocumentEvent {}
}
