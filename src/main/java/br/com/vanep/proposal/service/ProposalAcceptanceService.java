package br.com.vanep.proposal.service;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.repository.ProposalRepository;
import org.springframework.stereotype.Service;

// Not transactional: a flag cannot be read inside the transaction that accepts the proposal.
@Service
public class ProposalAcceptanceService {

  private final ProposalRepository proposals;
  private final ProposalService proposalService;
  private final FeatureFlagService featureFlags;

  public ProposalAcceptanceService(
      ProposalRepository proposals,
      ProposalService proposalService,
      FeatureFlagService featureFlags) {
    this.proposals = proposals;
    this.proposalService = proposalService;
    this.featureFlags = featureFlags;
  }

  public ProposalResponseDTO accept(
      String callerUid, String token, ProposalAcceptRequestDTO consent) {
    return proposalService.accept(callerUid, token, consent, isSignedDigitally(token));
  }

  // The family accepts, but the driver decides, so both follow the same flow. The acceptance itself
  // answers for a proposal that does not exist.
  boolean isSignedDigitally(String proposalToken) {
    return proposals
        .findDriverUidByToken(proposalToken)
        .filter(uid -> featureFlags.isEnabledFor(FeatureFlag.CONTRACT_SIGNATURE, uid))
        .isPresent();
  }
}
