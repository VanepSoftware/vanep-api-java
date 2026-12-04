package br.com.vanep.contracttemplate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.service.ContractPdfService;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

class ContractV1TextTest {

  private static final Pattern HEADING =
      Pattern.compile(
          "\\d{1,2}\\. \\p{Lu}.*|Quadro-resumo|Cláusulas gerais|Anexo I+ — .*|Aluno \\d+");
  private static final Pattern CLAUSE_BOUNDARY =
      Pattern.compile(
          "\\d{1,2}\\.\\d+\\s+.*|\\d{1,2}\\. \\p{Lu}.*|Anexo I+ — .*|Quadro-resumo|Cláusulas gerais|Assinatura eletrônica.*|.*, \\d{2}/\\d{2}/\\d{4}\\.");

  private final ContractTemplateService templates =
      new ContractTemplateService(mock(ContractTemplateRepository.class));
  private final ContractPdfService pdfs = new ContractPdfService();

  @Test
  void carriesTheFixedClausesOfTheProvisionalLegalRecommendations() throws IOException {
    String text = textOf(TermsSnapshotFixtures.oneDependent());

    assertThat(text)
        .contains("multa de 2% (dois por cento) do valor da parcela")
        .contains("juros de mora de 1% (um por cento) ao mês")
        .contains("em até 7 (sete) dias contados da assinatura")
        .contains("pagando apenas os dias de serviço já prestados")
        .contains("Medida Provisória nº 2.200-2/2001, art. 10, § 2º")
        .contains("Lei Geral de Proteção de Dados, art. 14")
        .contains("não presta o serviço de transporte")
        .contains("declara cumprir a regulamentação de transporte escolar do município")
        .contains("devidas também nos meses de férias escolares e não têm desconto pelas faltas")
        .contains("atraso de pagamento por mais de 30 (trinta) dias é justa causa")
        .contains("temporariamente com outro veículo ou outro condutor")
        .contains("desde que tenham as credenciais de transporte escolar válidas")
        .contains("Código Civil, art. 734")
        .contains("os apaga ao fim dele, salvo os que a lei o obrigue a guardar")
        .contains("só vale por aditivo a este contrato, aceito pelas duas partes")
        .contains("Os horários de embarque do Anexo I são os previstos no aceite")
        .contains(
            "O CONTRATADO pode ajustá-los conforme a rota, informando o CONTRATANTE pelo aplicativo")
        .contains("A mudança dos horários de embarque segue o item 2.2 e não depende de aditivo")
        .contains("Modelo provisório, pendente de revisão jurídica");
  }

  @Test
  void opensWithTheNumberAndTheSummaryAndClosesWithSignaturesAndAnnexes() throws IOException {
    String text = textOf(TermsSnapshotFixtures.oneDependent());

    assertThat(text)
        .contains("Contrato nº " + TermsSnapshotFixtures.CONTRACT_TOKEN)
        .contains("pela plataforma Vanep, a partir da proposta proposal-token, versão 2")
        .contains("Quadro-resumo")
        .contains("Contratante Maria Conceição, CPF 529.982.247-25")
        .contains("Parcelas 12 de R$ 350,00, com vencimento no dia 5")
        .contains("Rescisão Aviso prévio de 30 dias, sem multa")
        .contains("1.1 CONTRATANTE:", "7.3 O atraso de pagamento", "16.1 Fica eleito")
        .contains("Brasília/DF, 10/01/2027.")
        .contains(
            "CONTRATANTE: Maria Conceição, CPF 529.982.247-25",
            "CONTRATADO: Carlos Ribeiro, CPF 111.444.777-35")
        .contains(
            "As partes assinam este contrato eletronicamente pela plataforma Vanep, nos termos do"
                + " art. 10, §2º, da MP 2.200-2/2001.")
        .contains("junto do código de verificação deste documento")
        .contains("Anexo I — Alunos e serviço", "Anexo II — Credenciais conferidas no aceite");
    assertThat(text.indexOf("Quadro-resumo")).isLessThan(text.indexOf("1.1 CONTRATANTE:"));
    assertThat(text.indexOf("CONTRATADO: Carlos Ribeiro"))
        .isLessThan(text.indexOf("Anexo I — Alunos"));
  }

  @Test
  void writesTheTextInReadingOrderSoCopyAndSearchWork() throws IOException {
    String text = textOf(TermsSnapshotFixtures.oneDependent(), false);

    assertThat(text)
        .contains("1.1 CONTRATANTE: Maria Conceição, CPF 529.982.247-25, e-mail")
        .contains("maria@vanep.com.br, telefone (61) 99999-0000, residente e domiciliado em")
        .contains("1.2 CONTRATADO: Carlos Ribeiro, CPF 111.444.777-35, inscrito no CNPJ sob nº")
        .contains("1.3 VEÍCULO: Mercedes-Benz Sprinter, ano 2022, cor Branca, placa ABC1D23")
        .contains("Valor total R$ 4.200,00")
        .contains("Segunda-feira 06:40 12:10");
  }

  @Test
  void electsTheForumOfTheClientsDomicileWithoutNamingACity() throws IOException {
    assertThat(textOf(TermsSnapshotFixtures.oneDependent()))
        .contains(
            "Fica eleito o foro do domicílio do CONTRATANTE para resolver qualquer questão deste"
                + " contrato.");
  }

  @Test
  void qualifiesThePartiesTheVanAndTheCredentials() throws IOException {
    String text = textOf(TermsSnapshotFixtures.oneDependent());

    assertThat(text)
        .contains("Maria Conceição", "CPF 529.982.247-25")
        .contains(
            "residente e domiciliado em Rua das Acácias, 12, Taguatinga Norte, Brasília/DF, CEP"
                + " 72000-000")
        .contains("telefone (61) 99999-0000")
        .contains(
            "Carlos Ribeiro, CPF 111.444.777-35, inscrito no CNPJ sob nº 12.345.678/0001-90",
            "categoria D")
        .contains("residente e domiciliado em Rua dos Ipês, 300, Taguatinga Norte, Brasília/DF")
        .doesNotContain("condutor de transporte escolar.")
        .doesNotContain("representado")
        .contains("Mercedes-Benz Sprinter", "placa ABC1D23", "capacidade de 15 passageiros")
        .contains("Vistoria do veículo VIST-2026-11 31/05/2027")
        .contains("Certidão negativa criminal CERT-99 sem validade")
        .contains("Autorização do veículo para transporte escolar AUT-ESC-55 31/12/2027");
  }

  @Test
  void describesEachDependentWithPickupAndSchedule() throws IOException {
    String text = textOf(TermsSnapshotFixtures.oneDependent());

    assertThat(text)
        .contains("Aluno 1 Nome João Conceição Data de nascimento 10/05/2018")
        .contains("Escola Colégio São José")
        .contains(
            "Embarque e desembarque Quadra QNL 5, Conjunto A, 7, Taguatinga Norte, Brasília/DF,"
                + " CEP 72000-000")
        .contains("Dia Ida Volta Segunda-feira 06:40 12:10")
        .doesNotContain("Sim, manhã", "Terça-feira")
        .contains("de 01/02/2027 a 15/12/2027")
        .contains("R$ 4.200,00, em 12 parcelas mensais de R$ 350,00, com vencimento no dia 5");
  }

  @Test
  void leavesOutTheOptionalFieldsTheRegistryDoesNotHave() throws IOException {
    TermsSnapshot base = TermsSnapshotFixtures.oneDependent();
    TermsSnapshot.Client client = base.client();
    TermsSnapshot withoutOptionalFields =
        new TermsSnapshot(
            base.version(),
            base.contractToken(),
            new TermsSnapshot.Client(
                client.name(), client.cpf(), client.email(), null, client.address()),
            base.driver(),
            base.vehicle(),
            base.credentials(),
            List.of(
                new TermsSnapshot.Item(
                    "João Conceição",
                    null,
                    "Colégio São José",
                    base.items().getFirst().pickup(),
                    base.items().getFirst().slots())),
            base.terms(),
            base.proposal(),
            base.consent(),
            base.generatedAt());

    assertThat(textOf(withoutOptionalFields))
        .doesNotContain("telefone", "Data de nascimento")
        .contains("Escola Colégio São José");
  }

  @Test
  void aMissingLastInstallmentDoesNotBreakTheText() throws IOException {
    TermsSnapshot base = TermsSnapshotFixtures.oneDependent();
    TermsSnapshot.Terms terms = base.terms();
    TermsSnapshot withoutLast =
        TermsSnapshotFixtures.snapshot(
            base.items(),
            new TermsSnapshot.Terms(
                terms.startsOn(),
                terms.endsOn(),
                terms.totalAmount(),
                terms.installments(),
                terms.installmentAmount(),
                null,
                terms.dueDay(),
                terms.enrollmentFee(),
                terms.adjustmentPolicy(),
                terms.cancellationPolicy()),
            base.credentials(),
            null);

    assertThat(textOf(withoutLast)).contains("12 parcelas mensais de R$ 350,00, com vencimento");
  }

  @Test
  void namesEveryCredentialRequirementInPortuguese() throws IOException {
    List<TermsSnapshot.Credential> all =
        Arrays.stream(CredentialRequirement.values())
            .map(requirement -> new TermsSnapshot.Credential(requirement, null, null))
            .toList();
    TermsSnapshot base = TermsSnapshotFixtures.oneDependent();

    String text = textOf(TermsSnapshotFixtures.snapshot(base.items(), base.terms(), all, null));

    assertThat(text)
        .doesNotContain(
            Arrays.stream(CredentialRequirement.values())
                .map(requirement -> requirement.name())
                .toArray(String[]::new));
    assertThat(text).doesNotContain("Autorização municipal nº");
  }

  @Test
  void leavesTheEnrollmentFeeOutWhenThereIsNone() throws IOException {
    assertThat(textOf(TermsSnapshotFixtures.oneDependent())).doesNotContain("taxa de reserva de");
  }

  @Test
  void statesTheEnrollmentFeeAndItsRefundWhenThereIsOne() throws IOException {
    String text = textOf(TermsSnapshotFixtures.twoDependentsWithFee());

    assertThat(text)
        .contains("taxa de reserva de R$ 150,00")
        .contains("devolvida integralmente se o CONTRATANTE exercer o direito de arrependimento")
        .contains("João Conceição", "Ana Conceição", "Escola Árvore")
        .doesNotContain("CNPJ");
  }

  @Test
  void citesTheMunicipalAuthorizationOnlyWhenTheDriverHasOne() throws IOException {
    assertThat(textOf(TermsSnapshotFixtures.twoDependentsWithFee()))
        .contains("Autorização municipal nº 12345, válida até 31/12/2026");
    assertThat(textOf(TermsSnapshotFixtures.oneDependent()))
        .doesNotContain("Autorização municipal nº");
  }

  @Test
  void followsTheCancellationMenu() throws IOException {
    assertThat(textOf(withCancellation(CancellationPolicy.NOTICE_30_DAYS)))
        .contains("aviso prévio de 30 (trinta) dias")
        .contains("sem multa")
        .doesNotContain("10% (dez por cento)");
    assertThat(textOf(withCancellation(CancellationPolicy.NOTICE_30_DAYS_WITH_FEE)))
        .contains("aviso prévio de 30 (trinta) dias")
        .contains(
            "multa de 10% (dez por cento) do saldo restante do contrato, limitada ao valor de uma parcela")
        .contains(
            "Não há multa para o CONTRATANTE quando a rescisão decorrer de falha do CONTRATADO");
  }

  @Test
  void followsTheAdjustmentMenu() throws IOException {
    assertThat(textOf(withAdjustment(AdjustmentPolicy.NONE))).contains("não será reajustado");
    assertThat(textOf(withAdjustment(AdjustmentPolicy.IPCA_AT_RENEWAL)))
        .contains("variação acumulada do IPCA")
        .contains("Nenhuma das partes pode alterar o preço sozinha durante o período");
  }

  @Test
  void everyCharacterIsAtLeastTwelvePoints() throws IOException {
    try (PDDocument pdf = pdfOf(TermsSnapshotFixtures.twoDependentsWithFee())) {
      List<Float> sizes = new ArrayList<>();
      new PDFTextStripper() {
        @Override
        protected void writeString(String text, List<TextPosition> positions) {
          positions.stream()
              .filter(position -> !position.getUnicode().isBlank())
              .forEach(position -> sizes.add(position.getFontSizeInPt()));
        }
      }.getText(pdf);

      assertThat(sizes)
          .isNotEmpty()
          .allSatisfy(size -> assertThat(size).isGreaterThanOrEqualTo(12f));
    }
  }

  @Test
  void ignoresBlankOptionalFieldsWithoutBrokenPunctuation() throws IOException {
    TermsSnapshot base = TermsSnapshotFixtures.oneDependent();
    TermsSnapshot.Address sparseAddress =
        new TermsSnapshot.Address("   ", "Rua das Flores", "", "   ", " ", "Campinas", "SP");
    TermsSnapshot blankOptionals =
        new TermsSnapshot(
            base.version(),
            base.contractToken(),
            new TermsSnapshot.Client(
                base.client().name(),
                base.client().cpf(),
                base.client().email(),
                "   ",
                sparseAddress),
            new TermsSnapshot.Driver(
                base.driver().name(),
                base.driver().cpf(),
                "",
                sparseAddress,
                base.driver().cnhCategory()),
            base.vehicle(),
            List.of(
                new TermsSnapshot.Credential(
                    CredentialRequirement.MUNICIPAL_AUTHORIZATION, "  ", null)),
            base.items(),
            base.terms(),
            base.proposal(),
            base.consent(),
            base.generatedAt());

    String text = textOf(blankOptionals);

    assertThat(text)
        .doesNotContain("telefone ,")
        .doesNotContain("CNPJ sob nº")
        .doesNotContain("Autorização municipal nº")
        .doesNotContain(", ,")
        .doesNotContain("CEP ,")
        .contains("Rua das Flores, Campinas/SP");
  }

  @Test
  void neverEndsAPageWithAHeadingOrSplitsAClauseSubItem() throws IOException {
    for (TermsSnapshot snapshot : layoutVariations()) {
      try (PDDocument pdf = pdfOf(snapshot)) {
        boolean insideGeneralClauses = false;
        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
          List<String> lines = bodyLinesOf(pdf, page);
          assertThat(lines.getLast())
              .as("last line of page %d with %d students", page, snapshot.items().size())
              .doesNotMatch(HEADING);
          if (insideGeneralClauses) {
            assertThat(lines.getFirst())
                .as(
                    "first line of page %d after clauses with %d students",
                    page, snapshot.items().size())
                .matches(CLAUSE_BOUNDARY);
          }
          if (lines.stream().anyMatch(line -> line.equals("Cláusulas gerais"))) {
            insideGeneralClauses = true;
          }
          if (lines.stream().anyMatch(line -> line.startsWith("Anexo I —"))) {
            insideGeneralClauses = false;
          }
        }
      }
    }
  }

  private List<TermsSnapshot> layoutVariations() {
    List<TermsSnapshot> variations = new ArrayList<>();
    List<TermsSnapshot.Item> students = new ArrayList<>();
    for (String name : List.of("João Conceição", "Ana Conceição", "Pedro Conceição")) {
      students.add(TermsSnapshotFixtures.item(name, "Colégio São José"));
      for (BigDecimal fee : List.of(BigDecimal.ZERO, new BigDecimal("150.00"))) {
        for (AdjustmentPolicy adjustment : AdjustmentPolicy.values()) {
          for (CancellationPolicy cancellation : CancellationPolicy.values()) {
            for (List<TermsSnapshot.Credential> credentials :
                List.of(
                    TermsSnapshotFixtures.driverCredentials(),
                    TermsSnapshotFixtures.withMunicipalAuthorization())) {
              for (String cnpj : Arrays.asList(null, "12345678000190")) {
                variations.add(
                    TermsSnapshotFixtures.snapshot(
                        List.copyOf(students),
                        TermsSnapshotFixtures.terms(fee, adjustment, cancellation),
                        credentials,
                        cnpj));
              }
            }
          }
        }
      }
    }
    return variations;
  }

  private List<String> bodyLinesOf(PDDocument pdf, int page) throws IOException {
    PDFTextStripper stripper = new PDFTextStripper();
    stripper.setSortByPosition(true);
    stripper.setStartPage(page);
    stripper.setEndPage(page);
    List<String> lines =
        stripper.getText(pdf).lines().filter(line -> !line.isBlank()).map(String::strip).toList();
    return lines.subList(0, lines.size() - 1);
  }

  private TermsSnapshot withCancellation(CancellationPolicy cancellation) {
    return TermsSnapshotFixtures.withPolicies(AdjustmentPolicy.NONE, cancellation);
  }

  private TermsSnapshot withAdjustment(AdjustmentPolicy adjustment) {
    return TermsSnapshotFixtures.withPolicies(adjustment, CancellationPolicy.NOTICE_30_DAYS);
  }

  private String textOf(TermsSnapshot snapshot) throws IOException {
    return textOf(snapshot, true);
  }

  // Unsorted, the stripper follows the order the text is written in the file, which is what a
  // copy, a search or a screen reader gets.
  private String textOf(TermsSnapshot snapshot, boolean sortByPosition) throws IOException {
    try (PDDocument pdf = pdfOf(snapshot)) {
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setSortByPosition(sortByPosition);
      return stripper.getText(pdf).replaceAll("\\s+", " ");
    }
  }

  private PDDocument pdfOf(TermsSnapshot snapshot) throws IOException {
    String html = templates.renderHtml(PublishedContractTemplates.contractV1(), snapshot);
    return Loader.loadPDF(pdfs.render(html, snapshot.generatedAt()));
  }
}
