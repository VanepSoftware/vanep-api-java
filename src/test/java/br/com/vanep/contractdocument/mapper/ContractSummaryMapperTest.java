package br.com.vanep.contractdocument.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contractdocument.dto.ContractSummaryResponseDTO;
import br.com.vanep.contractdocument.enums.ContractSummaryClause;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;

class ContractSummaryMapperTest {

  private ContractSummaryMapper mapper;

  @BeforeEach
  void setUp() {
    ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    mapper = new ContractSummaryMapper(messages);
    LocaleContextHolder.setLocale(Locale.forLanguageTag("pt-BR"));
  }

  @AfterEach
  void tearDown() {
    LocaleContextHolder.resetLocaleContext();
  }

  @Test
  void repeatsTheTermsAndListsTheClausesInOrderWithoutTheFeeWhenThereIsNone() {
    ContractSummaryResponseDTO summary =
        mapper.toResponse(document(AdjustmentPolicy.NONE, CancellationPolicy.NOTICE_30_DAYS), true);

    assertThat(summary.driverName()).isEqualTo("Carlos Ribeiro");
    assertThat(summary.vehicle().plate()).isEqualTo("ABC1D23");
    assertThat(summary.vehicle().model()).isEqualTo("Sprinter");
    assertThat(summary.items().getFirst().dependentName()).isEqualTo("João Conceição");
    assertThat(summary.items().getFirst().schoolName()).isEqualTo("Colégio São José");
    assertThat(summary.items().getFirst().weekdays()).containsExactly(DayOfWeek.MONDAY);
    assertThat(summary.startsOn()).isEqualTo(LocalDate.of(2027, 2, 1));
    assertThat(summary.endsOn()).isEqualTo(LocalDate.of(2027, 12, 15));
    assertThat(summary.totalAmount()).isEqualByComparingTo("4200.00");
    assertThat(summary.installments()).isEqualTo(12);
    assertThat(summary.installmentAmount()).isEqualByComparingTo("350.00");
    assertThat(summary.lastInstallmentAmount()).isEqualByComparingTo("350.00");
    assertThat(summary.dueDay()).isEqualTo(5);
    assertThat(summary.enrollmentFee()).isNull();
    assertThat(summary.clauses())
        .extracting(clause -> clause.key())
        .containsExactly(
            ContractSummaryClause.INSTALLMENTS,
            ContractSummaryClause.LATE_PAYMENT,
            ContractSummaryClause.CANCELLATION,
            ContractSummaryClause.ADJUSTMENT,
            ContractSummaryClause.WITHDRAWAL);
    assertThat(summary.clauses())
        .allSatisfy(
            clause -> {
              assertThat(clause.title()).isNotBlank();
              assertThat(clause.text()).isNotBlank();
            });
  }

  @Test
  void eachMenuHasItsOwnText() {
    assertThat(textOf(AdjustmentPolicy.NONE, CancellationPolicy.NOTICE_30_DAYS, 2))
        .contains("30 dias", "sem multa", "mais de 30 dias");
    assertThat(textOf(AdjustmentPolicy.NONE, CancellationPolicy.NOTICE_30_DAYS_WITH_FEE, 2))
        .contains("10%", "limitada a uma parcela");
    assertThat(textOf(AdjustmentPolicy.NONE, CancellationPolicy.NOTICE_30_DAYS, 3))
        .contains("não é reajustado");
    assertThat(textOf(AdjustmentPolicy.IPCA_AT_RENEWAL, CancellationPolicy.NOTICE_30_DAYS, 3))
        .contains("IPCA");
  }

  @Test
  void everyPublishedTemplateHasTheTextsOfEveryMenu() {
    for (AdjustmentPolicy adjustment : AdjustmentPolicy.values()) {
      for (CancellationPolicy cancellation : CancellationPolicy.values()) {
        PublishedContractTemplates.ALL.forEach(
            entry -> {
              ContractDocumentModel document = document(adjustment, cancellation);
              document.getTemplate().setVersion(entry.version());
              ContractDocumentModel withFee = new ContractDocumentModel();
              withFee.setTemplate(document.getTemplate());
              withFee.setTermsSnapshot(TermsSnapshotFixtures.twoDependentsWithFee());

              assertThat(mapper.toResponse(document, true).clauses()).hasSize(5);
              assertThat(mapper.toResponse(withFee, true).clauses()).hasSize(6);
            });
      }
    }
  }

  @Test
  void addsTheEnrollmentFeeClauseWhenThereIsAFee() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setTemplate(PublishedContractTemplates.contractV1());
    document.setTermsSnapshot(TermsSnapshotFixtures.twoDependentsWithFee());

    ContractSummaryResponseDTO summary = mapper.toResponse(document, true);

    assertThat(summary.enrollmentFee()).isEqualByComparingTo("150.00");
    assertThat(summary.clauses().getLast().key()).isEqualTo(ContractSummaryClause.ENROLLMENT_FEE);
  }

  @Test
  void treatsNullEnrollmentFeeTheSameAsNoFee() {
    ContractDocumentModel.TermsSnapshot base = TermsSnapshotFixtures.oneDependent();
    ContractDocumentModel.TermsSnapshot.Terms baseTerms = base.terms();
    ContractDocumentModel.TermsSnapshot nullFee =
        new ContractDocumentModel.TermsSnapshot(
            base.version(),
            base.contractToken(),
            base.client(),
            base.driver(),
            base.vehicle(),
            base.credentials(),
            base.items(),
            new ContractDocumentModel.TermsSnapshot.Terms(
                baseTerms.startsOn(),
                baseTerms.endsOn(),
                baseTerms.totalAmount(),
                baseTerms.installments(),
                baseTerms.installmentAmount(),
                baseTerms.lastInstallmentAmount(),
                baseTerms.dueDay(),
                null,
                baseTerms.adjustmentPolicy(),
                baseTerms.cancellationPolicy()),
            base.proposal(),
            base.consent(),
            base.generatedAt());
    ContractDocumentModel document = new ContractDocumentModel();
    document.setTemplate(PublishedContractTemplates.contractV1());
    document.setTermsSnapshot(nullFee);

    ContractSummaryResponseDTO summary = mapper.toResponse(document, true);

    assertThat(summary.enrollmentFee()).isNull();
    assertThat(summary.clauses()).hasSize(5);
  }

  private String textOf(AdjustmentPolicy adjustment, CancellationPolicy cancellation, int index) {
    return mapper.toResponse(document(adjustment, cancellation), true).clauses().get(index).text();
  }

  private ContractDocumentModel document(
      AdjustmentPolicy adjustment, CancellationPolicy cancellation) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setTemplate(PublishedContractTemplates.contractV1());
    document.setTermsSnapshot(TermsSnapshotFixtures.withPolicies(adjustment, cancellation));
    return document;
  }
}
