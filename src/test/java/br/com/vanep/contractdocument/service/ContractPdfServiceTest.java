package br.com.vanep.contractdocument.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

class ContractPdfServiceTest {

  private static final Instant GENERATED_AT = Instant.parse("2027-01-15T13:30:00Z");
  private static final int CLAUSES = 18;

  private final ContractPdfService service = new ContractPdfService();

  @Test
  void keepsTheAccentsOfNamesAndSchools() throws IOException {
    try (PDDocument pdf = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT))) {
      String text = new PDFTextStripper().getText(pdf);

      assertThat(text).contains("João Conceição", "Colégio São José", "ç", "ã", "é");
    }
  }

  @Test
  void everyCharacterOfTheBodyIsAtLeastTwelvePoints() throws IOException {
    try (PDDocument pdf = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT))) {
      FontSizeCollector collector = new FontSizeCollector();
      collector.getText(pdf);

      assertThat(collector.sizes)
          .isNotEmpty()
          .allSatisfy(size -> assertThat(size).isGreaterThanOrEqualTo(12f));
    }
  }

  @Test
  void spreadsOverSeveralPagesWithoutSplittingAClause() throws IOException {
    try (PDDocument pdf = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT))) {
      List<String> pages = textByPage(pdf);

      assertThat(pages).hasSizeGreaterThanOrEqualTo(3);
      IntStream.rangeClosed(1, CLAUSES)
          .forEach(
              clause ->
                  assertThat(pages)
                      .as("clause %d starts and ends on the same page", clause)
                      .anySatisfy(
                          page ->
                              assertThat(page)
                                  .contains("Início da cláusula " + clause)
                                  .contains("Fim da cláusula " + clause)));
    }
  }

  @Test
  void embedsTheBundledFontInsteadOfAStandardOne() throws IOException {
    try (PDDocument pdf = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT))) {
      PDResources resources = pdf.getPage(0).getResources();
      List<String> fonts = new ArrayList<>();
      for (COSName name : resources.getFontNames()) {
        fonts.add(resources.getFont(name).getName());
      }

      assertThat(fonts).isNotEmpty().allSatisfy(font -> assertThat(font).contains("NotoSans"));
    }
  }

  @Test
  void theSameInputGivesTheSameBytes() {
    assertThat(service.render(contractHtml(), GENERATED_AT))
        .isEqualTo(service.render(contractHtml(), GENERATED_AT));
  }

  @Test
  void neverFetchesAResourceTheHtmlPointsTo() throws IOException {
    AtomicInteger requests = new AtomicInteger();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          exchange.sendResponseHeaders(404, -1);
          exchange.close();
        });
    server.start();
    try {
      String origin = "http://127.0.0.1:" + server.getAddress().getPort();
      String html =
          "<html><head><link rel=\"stylesheet\" href=\"%s/style.css\"/></head><body>"
                  .formatted(origin)
              + "<p>Contrato</p><img src=\"%s/logo.png\"/></body></html>".formatted(origin);

      assertThat(service.render(html, GENERATED_AT)).isNotEmpty();
      assertThat(requests).hasValue(0);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void twoContractsOfTheSameMillisecondGetDifferentIds() throws IOException {
    String other = contractHtml().replace("João Conceição", "Ana Conceição");
    try (PDDocument first = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT));
        PDDocument second = Loader.loadPDF(service.render(other, GENERATED_AT))) {
      assertThat(first.getDocument().getDocumentID())
          .isNotEqualTo(second.getDocument().getDocumentID());
    }
  }

  @Test
  void theMetadataComeFromGeneratedAt() throws IOException {
    try (PDDocument pdf = Loader.loadPDF(service.render(contractHtml(), GENERATED_AT))) {
      assertThat(pdf.getDocumentInformation().getCreationDate().toInstant())
          .isEqualTo(GENERATED_AT);
      assertThat(pdf.getDocumentInformation().getProducer()).isEqualTo(ContractPdfService.PRODUCER);
    }
  }

  private static List<String> textByPage(PDDocument pdf) throws IOException {
    List<String> pages = new ArrayList<>();
    PDFTextStripper stripper = new PDFTextStripper();
    for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
      stripper.setStartPage(page);
      stripper.setEndPage(page);
      pages.add(stripper.getText(pdf).replaceAll("\\s+", " "));
    }
    return pages;
  }

  private static String contractHtml() {
    StringBuilder clauses = new StringBuilder();
    for (int clause = 1; clause <= CLAUSES; clause++) {
      clauses
          .append("<div class=\"clause\"><h2>Cláusula ")
          .append(clause)
          .append("</h2><p>Início da cláusula ")
          .append(clause)
          .append(". ")
          .append(
              "O transporte do aluno João Conceição até o Colégio São José segue as condições"
                  + " acordadas, com a ida e a volta nos horários da agenda, a tolerância de"
                  + " espera combinada e a comunicação prévia de qualquer ausência. ".repeat(3))
          .append("Fim da cláusula ")
          .append(clause)
          .append(".</p></div>");
    }
    return """
        <html><head><style>
          @page { size: A4; margin: 2cm; }
          body { font-family: 'Noto Sans'; font-size: 12pt; }
          h2 { font-size: 14pt; font-weight: 700; }
          .clause { page-break-inside: avoid; }
        </style></head><body>
        <h1 style="font-size: 16pt">Contrato de transporte escolar</h1>
        %s
        </body></html>
        """
        .formatted(clauses);
  }

  private static final class FontSizeCollector extends PDFTextStripper {
    private final List<Float> sizes = new ArrayList<>();

    @Override
    protected void writeString(String text, List<TextPosition> positions) {
      positions.stream()
          .filter(position -> !position.getUnicode().isBlank())
          .forEach(position -> sizes.add(position.getFontSizeInPt()));
    }
  }
}
