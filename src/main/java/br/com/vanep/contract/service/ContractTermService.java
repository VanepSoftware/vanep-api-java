package br.com.vanep.contract.service;

import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import java.time.LocalDate;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ContractTermService {

  private static final Logger log = LoggerFactory.getLogger(ContractTermService.class);
  private static final Set<ContractStatus> ENDABLE_STATUSES =
      Set.of(ContractStatus.ACTIVE, ContractStatus.SUSPENDED);

  private final ContractRepository contracts;
  private final ClientDriverRepository links;
  private final ContractService contractService;
  private final TransactionTemplate transactions;
  private final ApplicationEventPublisher events;

  public ContractTermService(
      ContractRepository contracts,
      ClientDriverRepository links,
      ContractService contractService,
      PlatformTransactionManager transactionManager,
      ApplicationEventPublisher events) {
    this.contracts = contracts;
    this.links = links;
    this.contractService = contractService;
    this.transactions = new TransactionTemplate(transactionManager);
    this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.events = events;
  }

  public int endDue(LocalDate today, int limit) {
    int ended = 0;
    for (String token : contracts.findDueToEndTokens(today, Limit.of(limit))) {
      if (endOne(token, today)) {
        ended++;
      }
    }
    return ended;
  }

  public int activateDue(LocalDate today, int limit) {
    int activated = 0;
    for (String token : contracts.findDueToActivateTokens(today, Limit.of(limit))) {
      if (activateOne(token, today)) {
        activated++;
      }
    }
    return activated;
  }

  boolean endOne(String token, LocalDate today) {
    try {
      Boolean changed =
          transactions.execute(
              status -> {
                ContractModel contract = lockLinkAndRead(token);
                if (contract == null
                    || !ENDABLE_STATUSES.contains(contract.getStatus())
                    || !contract.getEndsOn().isBefore(today)) {
                  return false;
                }
                contractService.changeStatus(contract, ContractStatus.ENDED, today);
                return true;
              });
      return Boolean.TRUE.equals(changed);
    } catch (RuntimeException failure) {
      log.warn("Contract {} failed to end; retried next round.", token, failure);
      return false;
    }
  }

  boolean activateOne(String token, LocalDate today) {
    try {
      Boolean changed =
          transactions.execute(
              status -> {
                ContractModel contract = lockLinkAndRead(token);
                if (contract == null
                    || contract.getStatus() != ContractStatus.SIGNED
                    || contract.getStartsOn().isAfter(today)) {
                  return false;
                }
                contractService.changeStatus(contract, ContractStatus.ACTIVE, today);
                if (contract.getStartsOn().equals(today)) {
                  events.publishEvent(new ContractTermEvent.Started(contract.getToken()));
                }
                return true;
              });
      return Boolean.TRUE.equals(changed);
    } catch (RuntimeException failure) {
      log.warn("Contract {} failed to activate; retried next round.", token, failure);
      return false;
    }
  }

  // Lock the link before loading the contract so a concurrent manual transition finishes first and
  // the session reads fresh post-lock state.
  @Nullable ContractModel lockLinkAndRead(String token) {
    String linkToken = contracts.findClientDriverTokenByToken(token).orElse(null);
    if (linkToken == null) {
      return null;
    }
    links.lockByToken(linkToken);
    return contracts.findByToken(token).orElse(null);
  }
}
