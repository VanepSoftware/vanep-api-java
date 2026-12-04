import br.com.vanep.contractdocument.service.ContractPdfService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.text.PDFTextStripper;

// Renders a three-page contract-like HTML with the service from the built jar and prints the
// facts render-check.sh asserts: pages, fonts, accents and the render time of a warm renderer.
public class RenderCheck {
  public static void main(String[] args) throws Exception {
    StringBuilder clauses = new StringBuilder();
    for (int clause = 1; clause <= 18; clause++) {
      clauses.append("<div class=\"clause\"><h2>Cláusula ").append(clause).append("</h2><p>")
          .append("O transporte de João Conceição até o Colégio São José segue as condições acordadas. ".repeat(6))
          .append("</p></div>");
    }
    String html = "<html><head><style>@page { size: A4; margin: 2cm; } body { font-family: 'Noto Sans';"
        + " font-size: 12pt; } .clause { page-break-inside: avoid; }</style></head><body>"
        + clauses + "</body></html>";
    ContractPdfService service = new ContractPdfService();
    Instant generatedAt = Instant.parse("2027-01-15T13:30:00Z");
    service.render(html, generatedAt);
    long started = System.nanoTime();
    byte[] pdf = service.render(html, generatedAt);
    long millis = (System.nanoTime() - started) / 1_000_000;
    Files.write(Path.of(args[0]), pdf);
    try (PDDocument document = Loader.loadPDF(pdf)) {
      PDResources resources = document.getPage(0).getResources();
      StringBuilder fonts = new StringBuilder();
      for (COSName name : resources.getFontNames()) {
        fonts.append(resources.getFont(name).getName()).append(' ');
      }
      String text = new PDFTextStripper().getText(document);
      System.out.println("pages=" + document.getNumberOfPages());
      System.out.println("fonts=" + fonts.toString().trim());
      System.out.println("accents=" + (text.contains("João Conceição") && text.contains("Colégio São José")));
      System.out.println("render_ms=" + millis);
      System.out.println("bytes=" + pdf.length);
    }
  }
}
