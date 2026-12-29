package br.com.vanep.contractsignature.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

// What the parties read about the signing, with short push copy and full e-mail copy. The note of
// a refusal is never part of either.
@Service
public class ContractNoticeService {

  public record Notice(
      UserModel recipient,
      NotificationType type,
      String title,
      String body,
      @Nullable String emailBody) {

    public Notice(UserModel recipient, NotificationType type, String title, String body) {
      this(recipient, type, title, body, null);
    }
  }

  private static final Logger log = LoggerFactory.getLogger(ContractNoticeService.class);
  private static final String CANCELLED_WITHOUT_REASON =
      "notification.contract_cancelled.body_without_reason";
  private static final String SIGNED_EMAIL_MESSAGE = "contract.signed.email.message";
  private static final String CANCELLED_EMAIL_MESSAGE = "contract.cancelled.email.message";
  private static final String CANCELLED_EMAIL_MESSAGE_WITHOUT_REASON =
      "contract.cancelled.email.message_without_reason";
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("dd/MM").withZone(TripService.SERVICE_ZONE);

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
      case ContractSignatureEvent.ClientSigned _ -> writeDriverTurn(contract, document);
      case ContractSignatureEvent.Signed _ ->
          writeSigned(contract, terms, DATE.format(terms.terms().startsOn()));
      case ContractSignatureEvent.Cancelled cancelled -> writeCancelled(contract, terms, cancelled);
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
    NotificationType type = NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE;
    return List.of(
        new Notice(
            contract.getClientDriver().getDriver().getUser(),
            type,
            message(type.titleKey()),
            message(type.bodyKey(), terms.client().name(), DAY.format(deadline))));
  }

  List<Notice> writeSigned(ContractModel contract, TermsSnapshot terms, String startsOn) {
    ClientDriverModel link = contract.getClientDriver();
    NotificationType type = NotificationType.CONTRACT_SIGNED;
    String title = message(type.titleKey());
    String body = message(type.bodyKey());
    return List.of(
        new Notice(
            link.getClient().getUser(),
            type,
            title,
            body,
            message(SIGNED_EMAIL_MESSAGE, terms.driver().name(), startsOn)),
        new Notice(
            link.getDriver().getUser(),
            type,
            title,
            body,
            message(SIGNED_EMAIL_MESSAGE, terms.client().name(), startsOn)));
  }

  // Whoever refused did it in the app and is not told again.
  List<Notice> writeCancelled(
      ContractModel contract, TermsSnapshot terms, ContractSignatureEvent.Cancelled event) {
    ClientDriverModel link = contract.getClientDriver();
    String shortReason = describeShortReason(event);
    String emailReason = describeEmailReason(event);
    Notice toClient =
        writeCancelled(link.getClient().getUser(), terms.driver().name(), shortReason, emailReason);
    Notice toDriver =
        writeCancelled(link.getDriver().getUser(), terms.client().name(), shortReason, emailReason);
    return switch (event.reason()) {
      case CLIENT_REFUSED, CONTRACTED_ELSEWHERE -> List.of(toDriver);
      case DRIVER_REFUSED -> List.of(toClient);
      case SIGNATURE_EXPIRED, SLOT_TAKEN, ADMIN_CANCELLED -> List.of(toClient, toDriver);
    };
  }

  Notice writeCancelled(
      UserModel recipient,
      String otherParty,
      @Nullable String shortReason,
      @Nullable String emailReason) {
    NotificationType type = NotificationType.CONTRACT_CANCELLED;
    String body =
        shortReason == null
            ? message(CANCELLED_WITHOUT_REASON, otherParty)
            : message(type.bodyKey(), otherParty, shortReason);
    String emailBody =
        emailReason == null
            ? message(CANCELLED_EMAIL_MESSAGE_WITHOUT_REASON, otherParty)
            : message(CANCELLED_EMAIL_MESSAGE, otherParty, emailReason);
    return new Notice(recipient, type, message(type.titleKey()), body, emailBody);
  }

  String message(String key, Object... args) {
    return messages.getMessage(key, args.length == 0 ? null : args, PT_BR);
  }

  // Null for "Outro": its note is never shared, and "outro motivo" tells nothing.
  @Nullable String describeShortReason(ContractSignatureEvent.Cancelled event) {
    return switch (event.reason()) {
      case CLIENT_REFUSED, DRIVER_REFUSED ->
          event.refusalReason() == null || event.refusalReason() == ContractRefusalReason.OTHER
              ? null
              : message("notification.contract_cancelled.reason." + event.refusalReason());
      case SIGNATURE_EXPIRED, SLOT_TAKEN, ADMIN_CANCELLED, CONTRACTED_ELSEWHERE ->
          message("notification.contract_cancelled.reason." + event.reason());
    };
  }

  @Nullable String describeEmailReason(ContractSignatureEvent.Cancelled event) {
    return switch (event.reason()) {
      case CLIENT_REFUSED, DRIVER_REFUSED ->
          event.refusalReason() == null || event.refusalReason() == ContractRefusalReason.OTHER
              ? null
              : message("contract.refusal.reason." + event.refusalReason());
      case SIGNATURE_EXPIRED, SLOT_TAKEN, ADMIN_CANCELLED, CONTRACTED_ELSEWHERE ->
          message("contract.cancel.reason." + event.reason());
    };
  }
}
