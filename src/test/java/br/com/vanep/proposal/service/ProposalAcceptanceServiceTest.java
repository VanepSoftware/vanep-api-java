package br.com.vanep.proposal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.repository.ProposalRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProposalAcceptanceServiceTest {

  private static final ProposalAcceptRequestDTO CONSENT = new ProposalAcceptRequestDTO(true);

  @Mock private ProposalRepository proposals;
  @Mock private ProposalService proposalService;
  @Mock private FeatureFlagService featureFlags;
  @InjectMocks private ProposalAcceptanceService acceptance;

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theFlagOfTheDriverGoesToTheAcceptance(boolean enabled) {
    ProposalResponseDTO accepted = mock();
    when(proposals.findDriverUidByToken("proposal")).thenReturn(Optional.of("driver-uid"));
    when(featureFlags.isEnabledFor(FeatureFlag.CONTRACT_SIGNATURE, "driver-uid"))
        .thenReturn(enabled);
    when(proposalService.accept("client-uid", "proposal", CONSENT, enabled)).thenReturn(accepted);

    assertThat(acceptance.accept("client-uid", "proposal", CONSENT)).isSameAs(accepted);
  }

  @Test
  void anUnknownProposalIsLeftForTheAcceptanceToRefuse() {
    ProposalResponseDTO answer = mock();
    when(proposals.findDriverUidByToken("missing")).thenReturn(Optional.empty());
    when(proposalService.accept("client-uid", "missing", CONSENT, false)).thenReturn(answer);

    assertThat(acceptance.accept("client-uid", "missing", CONSENT)).isSameAs(answer);
    verifyNoInteractions(featureFlags);
  }
}
