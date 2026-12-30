package br.com.vanep.proposal.event;

import br.com.vanep.proposal.enums.ProposalAdjustmentField;

public sealed interface ProposalEvent {

  String proposalToken();

  record Sent(String proposalToken, String clientUid) implements ProposalEvent {}

  record AdjustmentRequested(String proposalToken, String driverUid, ProposalAdjustmentField field)
      implements ProposalEvent {}

  record Accepted(String proposalToken, String driverUid, String contractToken)
      implements ProposalEvent {}

  record Declined(String proposalToken, String driverUid) implements ProposalEvent {}

  record Withdrawn(String proposalToken, String clientUid) implements ProposalEvent {}

  record KeptCurrent(String proposalToken, String clientUid) implements ProposalEvent {}
}
