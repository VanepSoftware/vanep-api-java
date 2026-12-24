package br.com.vanep.competingnegotiation.handler;

import br.com.vanep.competingnegotiation.service.CompetingNegotiationService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import org.springframework.stereotype.Component;

@Component
public class RetireCompetingNegotiationsJobHandler
    implements JobHandler<RetireCompetingNegotiationsJobHandler.Payload> {

  public record Payload(String contractToken) {}

  private final CompetingNegotiationService service;

  public RetireCompetingNegotiationsJobHandler(CompetingNegotiationService service) {
    this.service = service;
  }

  @Override
  public JobType type() {
    return JobType.RETIRE_COMPETING_NEGOTIATIONS;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  public boolean transactional() {
    return false;
  }

  @Override
  public void perform(Payload payload) {
    if (payload == null || payload.contractToken() == null || payload.contractToken().isBlank()) {
      throw new PermanentJobFailureException("Competing retirement job has no contract token.");
    }
    service.retireFor(payload.contractToken());
  }
}
