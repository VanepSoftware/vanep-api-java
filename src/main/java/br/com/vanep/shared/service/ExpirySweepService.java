package br.com.vanep.shared.service;

import br.com.vanep.assistant.service.AssistantInviteService;
import br.com.vanep.auth.signup.SignupEmailCodeService;
import br.com.vanep.contract.service.ContractTermService;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.trip.service.TripService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "vanep.expiry-sweep.enabled", havingValue = "true")
public class ExpirySweepService {

  private static final Logger log = LoggerFactory.getLogger(ExpirySweepService.class);

  private final Clock clock;
  private final ProposalService proposals;
  private final ServiceRequestService requests;
  private final ContractTermService contractTerms;
  private final AssistantInviteService assistantInvites;
  private final SignupEmailCodeService signupEmailCodes;
  private final int batchSize;

  public ExpirySweepService(
      Clock clock,
      ProposalService proposals,
      ServiceRequestService requests,
      ContractTermService contractTerms,
      AssistantInviteService assistantInvites,
      SignupEmailCodeService signupEmailCodes,
      @Value("${vanep.expiry-sweep.batch-size}") int batchSize) {
    this.clock = clock;
    this.proposals = proposals;
    this.requests = requests;
    this.contractTerms = contractTerms;
    this.assistantInvites = assistantInvites;
    this.signupEmailCodes = signupEmailCodes;
    this.batchSize = batchSize;
  }

  // Proposals first: an expired proposal reopens its request with a new deadline instead of
  // letting it expire in the same round. Contracts end before activating so a succeeding contract
  // on the same pair can go into force in the same round.
  @Scheduled(fixedDelayString = "${vanep.expiry-sweep.interval}")
  public void expireOverdue() {
    Instant now = clock.instant();
    LocalDate today = LocalDate.now(clock.withZone(TripService.SERVICE_ZONE));
    int expiredProposals = proposals.expireOverdue(now, batchSize);
    int expiredRequests = requests.expireOverdue(now, batchSize);
    int endedContracts = contractTerms.endDue(today, batchSize);
    int activatedContracts = contractTerms.activateDue(today, batchSize);
    int expiredInvites = assistantInvites.expireOverdue(now, batchSize);
    int deletedCodes = signupEmailCodes.deleteOld(now);
    if (expiredProposals
            + expiredRequests
            + endedContracts
            + activatedContracts
            + expiredInvites
            + deletedCodes
        > 0) {
      log.info(
          "Expiry sweep: {} proposals and {} service requests expired; {} contracts ended and {}"
              + " activated; {} assistant invites expired; {} sign-up codes deleted.",
          expiredProposals,
          expiredRequests,
          endedContracts,
          activatedContracts,
          expiredInvites,
          deletedCodes);
    }
  }
}
