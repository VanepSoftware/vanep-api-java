package br.com.vanep.contract.event;

public sealed interface ContractTermEvent {

  String contractToken();

  record Started(String contractToken) implements ContractTermEvent {}
}
