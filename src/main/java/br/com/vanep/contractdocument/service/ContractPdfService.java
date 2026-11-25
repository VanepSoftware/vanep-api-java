package br.com.vanep.contractdocument.service;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class ContractPdfService {

  static final String PRODUCER = "Vanep";

  private static final String FONT_FAMILY = "Noto Sans";

  private static final String REGULAR_FONT = "fonts/NotoSans-Regular.ttf";
  private static final String BOLD_FONT = "fonts/NotoSans-Bold.ttf";

  // The same HTML and generatedAt give the same bytes: the dates, the producer and the document
  // id come from the input, never from the clock.
  public byte[] render(String html, Instant generatedAt) {
    try (PDDocument document = new PDDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PdfRendererBuilder builder =
          new PdfRendererBuilder()
              .usePDDocument(document)
              .useExternalResourceAccessControl(
                  (uri, type) -> false, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)
              .withHtmlContent(html, null)
              .useFont(() -> openFont(REGULAR_FONT), FONT_FAMILY, 400, FontStyle.NORMAL, true)
              .useFont(() -> openFont(BOLD_FONT), FONT_FAMILY, 700, FontStyle.NORMAL, true);
      try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
        renderer.layout();
        renderer.createPDFWithoutClosing();
      }
      stampMetadata(document, html, generatedAt);
      document.save(out);
      return out.toByteArray();
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not render the contract PDF", failure);
    }
  }

  void stampMetadata(PDDocument document, String html, Instant generatedAt) {
    Calendar moment = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
    moment.setTimeInMillis(generatedAt.toEpochMilli());
    PDDocumentInformation information = document.getDocumentInformation();
    information.setCreationDate(moment);
    information.setModificationDate(moment);
    information.setProducer(PRODUCER);
    document.setDocumentId(generatedAt.toEpochMilli() ^ contentFingerprint(html));
  }

  // Part of the PDF /ID, so two contracts generated in the same millisecond still differ.
  long contentFingerprint(String html) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(html.getBytes(StandardCharsets.UTF_8));
      return ByteBuffer.wrap(digest).getLong();
    } catch (NoSuchAlgorithmException missing) {
      throw new IllegalStateException(missing);
    }
  }

  InputStream openFont(String path) {
    try {
      return new ClassPathResource(path).getInputStream();
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not open the contract font " + path, failure);
    }
  }
}
