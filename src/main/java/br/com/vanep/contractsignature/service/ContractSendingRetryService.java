package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import org.springframework.stereotype.Service;

@Service
public class ContractSendingRetryService {

  private final ContractRepository contracts;
  private final ContractSignatureService signatures;
  private final FeatureFlagService featureFlags;

  public ContractSendingRetryService(
      ContractRepository contracts,
      ContractSignatureService signatures,
      FeatureFlagService featureFlags) {
    this.contracts = contracts;
    this.signatures = signatures;
    this.featureFlags = featureFlags;
  }

  public void retrySending(String contractToken) {
    signatures.retrySending(contractToken, isSigningOnForDriver(contractToken));
  }

  boolean isSigningOnForDriver(String contractToken) {
    return contracts
        .findDriverUidByToken(contractToken)
        .filter(uid -> featureFlags.isEnabledFor(FeatureFlag.CONTRACT_SIGNATURE, uid))
        .isPresent();
  }
}
