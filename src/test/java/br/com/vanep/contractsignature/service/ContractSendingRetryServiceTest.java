package br.com.vanep.contractsignature.service;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContractSendingRetryServiceTest {

  @Mock private ContractRepository contracts;
  @Mock private ContractSignatureService signatures;
  @Mock private FeatureFlagService featureFlags;
  @InjectMocks private ContractSendingRetryService retries;

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theFlagOfTheDriverGoesToTheSending(boolean enabled) {
    when(contracts.findDriverUidByToken("contract")).thenReturn(Optional.of("driver-uid"));
    when(featureFlags.isEnabledFor(FeatureFlag.CONTRACT_SIGNATURE, "driver-uid"))
        .thenReturn(enabled);

    retries.retrySending("contract");

    verify(signatures).retrySending("contract", enabled);
  }

  @Test
  void anUnknownContractIsLeftForTheSendingToRefuse() {
    when(contracts.findDriverUidByToken("missing")).thenReturn(Optional.empty());

    retries.retrySending("missing");

    verify(signatures).retrySending("missing", false);
    verifyNoInteractions(featureFlags);
  }
}
