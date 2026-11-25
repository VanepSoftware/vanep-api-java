package br.com.vanep.contracttemplate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.exception.ContractTemplateChangedException;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ContractTemplateServiceTest {

  private final ContractTemplateRepository templates = mock(ContractTemplateRepository.class);
  private final ContractTemplateService service = new ContractTemplateService(templates);

  @Test
  void findsThePublishedVersionOfTheType() {
    ContractTemplateModel published = PublishedContractTemplates.contractV1();
    when(templates.findByContractTypeAndStatus(
            ContractTemplateType.CONTRACT, ContractTemplateStatus.PUBLISHED))
        .thenReturn(Optional.of(published));

    assertThat(service.findPublished(ContractTemplateType.CONTRACT)).isSameAs(published);
  }

  @Test
  void aTypeWithoutPublishedVersionGeneratesNothing() {
    assertThatThrownBy(() -> service.findPublished(ContractTemplateType.AMENDMENT))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("AMENDMENT");
  }

  @Test
  void aTemplateEditedAfterPublicationGeneratesNothing() {
    ContractTemplateModel edited = PublishedContractTemplates.contractV1();
    edited.setBodySha256("0".repeat(64));

    assertThatThrownBy(() -> service.ensureUnchanged(edited))
        .isInstanceOf(ContractTemplateChangedException.class)
        .hasMessageContaining("CONTRACT v1");
    assertThatThrownBy(() -> service.renderHtml(edited, TermsSnapshotFixtures.oneDependent()))
        .isInstanceOf(ContractTemplateChangedException.class)
        .hasMessageContaining("CONTRACT v1");
  }

  @Test
  void rendersAnArchivedTemplateVersionFromItsOwnRecord() {
    ContractTemplateModel archived = PublishedContractTemplates.contractV1();
    archived.setStatus(ContractTemplateStatus.ARCHIVED);

    String html = service.renderHtml(archived, TermsSnapshotFixtures.oneDependent());

    assertThat(html).contains("João Conceição", "Colégio São José", "ABC1D23");
  }

  @Test
  void aMissingTemplateFileFailsAsChanged() {
    ContractTemplateModel missing = PublishedContractTemplates.contractV1();
    missing.setResourcePath("templates/contract/missing-v99.html");

    assertThatThrownBy(() -> service.ensureUnchanged(missing))
        .isInstanceOf(ContractTemplateChangedException.class)
        .hasMessageContaining("CONTRACT v1");
  }

  @Test
  void aTemplateOutsideTheContractFolderIsRefused() {
    ContractTemplateModel outside = PublishedContractTemplates.contractV1();
    outside.setResourcePath("templates/email/proposal-accepted.html");
    outside.setBodySha256(ContractTemplateService.sha256Of(outside.getResourcePath()));

    assertThatThrownBy(() -> service.ensureUnchanged(outside))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("outside");
    assertThatThrownBy(() -> service.renderHtml(outside, TermsSnapshotFixtures.oneDependent()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("outside");
  }

  @Test
  void aPathThatClimbsOutOfTheContractFolderIsRefused() {
    ContractTemplateModel climbing = PublishedContractTemplates.contractV1();
    climbing.setResourcePath("templates/contract/../email/proposal-accepted.html");
    climbing.setBodySha256(ContractTemplateService.sha256Of(climbing.getResourcePath()));

    assertThatThrownBy(() -> service.renderHtml(climbing, TermsSnapshotFixtures.oneDependent()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("outside");
  }

  @Test
  void rendersThePublishedTextFromTheSnapshot() {
    String html =
        service.renderHtml(
            PublishedContractTemplates.contractV1(), TermsSnapshotFixtures.oneDependent());

    assertThat(html).contains("João Conceição", "Colégio São José", "ABC1D23");
  }
}
