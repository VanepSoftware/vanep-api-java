package br.com.vanep.shared.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

import br.com.vanep.assistant.service.AssistantInviteService;
import br.com.vanep.auth.signup.SignupEmailCodeService;
import br.com.vanep.contract.service.ContractTermService;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ExpirySweepServiceTest {

  // 01:00 UTC on Oct 24 is still Oct 23 in America/Sao_Paulo.
  private static final Instant NOW = Instant.parse("2026-10-24T01:00:00Z");
  private static final LocalDate SAO_PAULO_TODAY = LocalDate.of(2026, 10, 23);

  @Mock private ProposalService proposals;
  @Mock private ServiceRequestService requests;
  @Mock private ContractTermService contractTerms;
  @Mock private AssistantInviteService assistantInvites;
  @Mock private SignupEmailCodeService signupEmailCodes;

  @Test
  void expiresProposalsThenRequestsThenEndsAndActivatesContractsInSaoPauloDate() {
    ExpirySweepService sweep =
        new ExpirySweepService(
            Clock.fixed(NOW, ZoneOffset.UTC),
            proposals,
            requests,
            contractTerms,
            assistantInvites,
            signupEmailCodes,
            200);

    sweep.expireOverdue();

    InOrder order = inOrder(proposals, requests, contractTerms);
    order.verify(proposals).expireOverdue(NOW, 200);
    order.verify(requests).expireOverdue(NOW, 200);
    order.verify(contractTerms).endDue(SAO_PAULO_TODAY, 200);
    order.verify(contractTerms).activateDue(SAO_PAULO_TODAY, 200);
    verify(assistantInvites).expireOverdue(NOW, 200);
    verify(signupEmailCodes).deleteOld(NOW);
  }
}
