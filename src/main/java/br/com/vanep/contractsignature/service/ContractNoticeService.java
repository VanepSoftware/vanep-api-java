package br.com.vanep.contractsignature.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

// What the parties read about the signing, in pushes and e-mails alike. The note of a refusal is
// never part of it.
@Service
public class ContractNoticeService {

  public record Notice(UserModel recipient, NotificationType type, String title, String body) {}

  private static final Logger log = LoggerFactory.getLogger(ContractNoticeService.class);
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter DAY_AND_TIME =
      DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm").withZone(TripService.SERVICE_ZONE);

  private final ContractRepository contracts;
  private final ContractDocumentRepository documents;
  private final SignatureDeadlinePolicy deadlines;
  private final MessageSource messages;

  public ContractNoticeService(
      ContractRepository contracts,
      ContractDocumentRepository documents,
      SignatureDeadlinePolicy deadlines,
      MessageSource messages) {
    this.contracts = contracts;
    this.documents = documents;
    this.deadlines = deadlines;
    this.messages = messages;
  }

  public List<Notice> write(ContractSignatureEvent event) {
    ContractModel contract = contracts.findByToken(event.contractToken()).orElse(null);
    ContractDocumentModel document =
        contract == null ? null : documents.findByContractId(contract.getId()).orElse(null);
    if (contract == null || document == null) {
      log.warn("No notice written: contract {} not found.", event.contractToken());
      return List.of();
    }
    TermsSnapshot terms = document.getTermsSnapshot();
    return switch (event) {
      case ContractSignatureEvent.ClientSigned turn -> writeDriverTurn(contract, document);
      case ContractSignatureEvent.Signed signed ->
          writeToBoth(
              contract,
              terms,
              NotificationType.CONTRACT_SIGNED,
              DATE.format(terms.terms().startsOn()));
      case ContractSignatureEvent.Cancelled cancelled ->
          writeToBoth(
              contract,
              terms,
              NotificationType.CONTRACT_CANCELLED,
              describeReason(cancelled, terms));
    };
  }

  // The same news can bring the client's signature and the driver's refusal.
  List<Notice> writeDriverTurn(ContractModel contract, ContractDocumentModel document) {
    if (contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      return List.of();
    }
    Instant deadline = deadlines.findTurnDeadline(document, SignatureStatus.AWAITING_DRIVER);
    if (deadline == null) {
      return List.of();
    }
    TermsSnapshot terms = document.getTermsSnapshot();
    List<String> students =
        terms.items().stream()
            .map(item -> PersonNames.findFirstName(item.dependentName()))
            .toList();
    return List.of(
        write(
            contract.getClientDriver().getDriver().getUser(),
            NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE,
            terms.client().name(),
            PersonNames.join(students),
            DAY_AND_TIME.format(deadline)));
  }

  List<Notice> writeToBoth(
      ContractModel contract, TermsSnapshot terms, NotificationType type, String detail) {
    ClientDriverModel link = contract.getClientDriver();
    return List.of(
        write(link.getClient().getUser(), type, terms.driver().name(), detail),
        write(link.getDriver().getUser(), type, terms.client().name(), detail));
  }

  Notice write(UserModel recipient, NotificationType type, Object... bodyArgs) {
    return new Notice(
        recipient,
        type,
        messages.getMessage(type.titleKey(), null, PT_BR),
        messages.getMessage(type.bodyKey(), bodyArgs, PT_BR));
  }

  String describeReason(ContractSignatureEvent.Cancelled event, TermsSnapshot terms) {
    return switch (event.reason()) {
      case CLIENT_REFUSED -> describeRefusal(event, terms.client().name());
      case DRIVER_REFUSED -> describeRefusal(event, terms.driver().name());
      case SIGNATURE_EXPIRED, SLOT_TAKEN, ADMIN_CANCELLED ->
          messages.getMessage("contract.cancel.reason." + event.reason(), null, PT_BR);
    };
  }

  String describeRefusal(ContractSignatureEvent.Cancelled event, String refusedBy) {
    String reason =
        messages.getMessage("contract.refusal.reason." + event.refusalReason(), null, PT_BR);
    return messages.getMessage(
        "contract.cancel.reason.REFUSED", new Object[] {refusedBy, reason}, PT_BR);
  }
}
