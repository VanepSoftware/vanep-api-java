package br.com.vanep.contractdocument.handler;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractdocument.exception.ContractDocumentRenderException;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.ContractPdfService;
import br.com.vanep.contracttemplate.exception.ContractTemplateChangedException;
import br.com.vanep.contracttemplate.service.ContractTemplateService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.media.enums.MediaSlot;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.media.storage.StorageException;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.hash.Sha256;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class GenerateContractPdfJobHandler
    implements JobHandler<GenerateContractPdfJobHandler.Payload> {

  static final Duration LATE_THRESHOLD = Duration.ofSeconds(60);

  public record Payload(String contractToken) {}

  private final ContractDocumentRepository documents;
  private final ContractTemplateService templates;
  private final ContractPdfService pdfs;
  private final MediaFileService mediaFiles;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public GenerateContractPdfJobHandler(
      ContractDocumentRepository documents,
      ContractTemplateService templates,
      ContractPdfService pdfs,
      MediaFileService mediaFiles,
      ApplicationEventPublisher events,
      Clock clock) {
    this.documents = documents;
    this.templates = templates;
    this.pdfs = pdfs;
    this.mediaFiles = mediaFiles;
    this.events = events;
    this.clock = clock;
  }

  @Override
  public JobType type() {
    return JobType.GENERATE_CONTRACT_PDF;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  public void perform(Payload payload) {
    if (payload == null || payload.contractToken() == null || payload.contractToken().isBlank()) {
      throw new PermanentJobFailureException("Contract token is required to print PDF");
    }
    ContractDocumentModel document =
        documents
            .lockByContractToken(payload.contractToken())
            .orElseThrow(
                () ->
                    new PermanentJobFailureException(
                        "Contract document not found for contract " + payload.contractToken()));

    if (document.getStatus() == ContractDocumentStatus.READY) {
      return;
    }

    boolean recoveredFromFailure = document.getStatus() == ContractDocumentStatus.FAILED;
    // Resolve the lazy template before renderPdf's catch-all so a transient DB error is retried.
    var template = document.getTemplate();
    template.getResourcePath();
    byte[] pdf = renderPdf(template, document);
    String sha256 = Sha256.hexOf(pdf);
    MediaFileModel file = storePdf(payload.contractToken(), pdf);

    Instant renderedAt = clock.instant();
    int updated = documents.markReady(document.getId(), file.getId(), sha256, renderedAt);
    if (updated == 0) {
      return;
    }

    boolean late =
        Duration.between(document.getCreatedAt(), renderedAt).compareTo(LATE_THRESHOLD) > 0;
    events.publishEvent(
        new ContractDocumentEvent.Ready(payload.contractToken(), recoveredFromFailure, late));
  }

  byte[] renderPdf(
      br.com.vanep.contracttemplate.model.ContractTemplateModel template,
      ContractDocumentModel document) {
    try {
      String html = templates.renderHtml(template, document.getTermsSnapshot());
      return pdfs.render(html, document.getTermsSnapshot().generatedAt());
    } catch (ContractTemplateChangedException changed) {
      throw permanent(ContractDocumentFailureCode.TEMPLATE_CHANGED, changed);
    } catch (RuntimeException failure) {
      throw permanent(ContractDocumentFailureCode.RENDER_FAILED, failure);
    }
  }

  MediaFileModel storePdf(String contractToken, byte[] pdf) {
    try {
      return mediaFiles.store(
          MediaSlot.CONTRACT_PDF, contractToken, pdf, "contrato-" + contractToken + ".pdf");
    } catch (StorageException | UncheckedIOException failure) {
      throw new ContractDocumentRenderException(
          ContractDocumentFailureCode.STORAGE_FAILED,
          "Could not store PDF for contract " + contractToken,
          failure);
    } catch (ApiProblemException | ResponseStatusException rejected) {
      throw permanent(ContractDocumentFailureCode.RENDER_FAILED, rejected);
    }
  }

  static PermanentJobFailureException permanent(
      ContractDocumentFailureCode code, RuntimeException cause) {
    return new PermanentJobFailureException(
        cause.getMessage(), new ContractDocumentRenderException(code, cause.getMessage(), cause));
  }
}
