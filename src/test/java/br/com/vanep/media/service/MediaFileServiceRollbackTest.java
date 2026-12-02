package br.com.vanep.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.media.enums.MediaSlot;
import br.com.vanep.media.enums.MediaVisibility;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.repository.MediaFileRepository;
import br.com.vanep.media.storage.StorageService;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class MediaFileServiceRollbackTest {

  private static final byte[] PDF = "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

  @Autowired private MediaFileService media;
  @Autowired private MediaFileRepository repository;
  @Autowired private StorageService storage;
  @Autowired private TransactionTemplate transactions;
  @Autowired private MessageSource messages;

  @Test
  void aCommittedContractPdfKeepsItsFileAndRow() {
    MediaFileModel stored =
        transactions.execute(
            status -> media.store(MediaSlot.CONTRACT_PDF, "contract-token", PDF, "contract.pdf"));

    assertThat(stored.getObjectKey()).startsWith("contract/contract-token/document/");
    assertThat(stored.getMimeType()).isEqualTo("application/pdf");
    assertThat(stored.getVisibility()).isEqualTo(MediaVisibility.PRIVATE);
    assertThat(storage.exists(stored.getObjectKey())).isTrue();
    assertThat(repository.findByToken(stored.getToken())).isPresent();
  }

  @Test
  void aRolledBackGenerationLeavesNoFileBehind() {
    AtomicReference<String> objectKey = new AtomicReference<>();

    assertThatThrownBy(
            () ->
                transactions.executeWithoutResult(
                    status -> {
                      objectKey.set(
                          media
                              .store(MediaSlot.CONTRACT_PDF, "contract-token", PDF, "contract.pdf")
                              .getObjectKey());
                      throw new IllegalStateException("the contract could not be saved");
                    }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(storage.exists(objectKey.get())).isFalse();
    assertThat(repository.count()).isZero();
  }

  @Test
  void aRolledBackUploadLeavesNoFileBehind() {
    AtomicReference<String> objectKey = new AtomicReference<>();
    MockMultipartFile upload = new MockMultipartFile("file", "crlv.pdf", "application/pdf", PDF);

    assertThatThrownBy(
            () ->
                transactions.executeWithoutResult(
                    status -> {
                      objectKey.set(
                          media
                              .store(MediaSlot.VEHICLE_DOCUMENT_FILE, "vehicle-token", upload)
                              .getObjectKey());
                      throw new IllegalStateException("the document could not be saved");
                    }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(storage.exists(objectKey.get())).isFalse();
  }

  @Test
  void theContractSlotRefusesAnImage() {
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0};

    assertThatThrownBy(() -> media.store(MediaSlot.CONTRACT_PDF, "contract-token", png, "x.png"))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(error.getReason())
                  .isEqualTo(
                      messages.getMessage(
                          "media.mime.not_allowed", null, LocaleContextHolder.getLocale()));
            });
  }
}
