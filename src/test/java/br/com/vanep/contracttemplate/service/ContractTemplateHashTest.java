package br.com.vanep.contracttemplate.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ContractTemplateHashTest {

  private static final Path FOLDER = Path.of("src/main/resources/templates/contract");

  @Test
  void everyPublishedTemplateStillHasTheHashItWasPublishedWith() {
    PublishedContractTemplates.ALL.forEach(
        entry ->
            assertThat(ContractTemplateService.sha256Of(entry.resourcePath()))
                .as("%s v%d was edited after publication", entry.type(), entry.version())
                .isEqualTo(entry.sha256()));
  }

  @Test
  void everyPublishedTemplateIsInsertedByAMigrationWithTheSameHash() throws IOException {
    String migrations;
    try (Stream<Path> files = Files.list(Path.of("src/main/resources/db/migration"))) {
      migrations =
          files
              .map(
                  file -> {
                    try {
                      return Files.readString(file);
                    } catch (IOException failure) {
                      throw new IllegalStateException(failure);
                    }
                  })
              .reduce("", (all, migration) -> all + migration);
    }

    PublishedContractTemplates.ALL.forEach(
        entry ->
            assertThat(migrations)
                .as("%s v%d", entry.type(), entry.version())
                .containsPattern(
                    "'%s', %d, '\\w+', '%s',\\s+'%s'"
                        .formatted(
                            entry.type(), entry.version(), entry.resourcePath(), entry.sha256())));
  }

  @Test
  void everyFileInTheFolderIsARegisteredVersion() throws IOException {
    try (Stream<Path> files = Files.list(FOLDER)) {
      List<String> onDisk =
          files.map(file -> "templates/contract/" + file.getFileName()).sorted().toList();

      assertThat(onDisk)
          .containsExactlyElementsOf(
              PublishedContractTemplates.ALL.stream()
                  .map(entry -> entry.resourcePath())
                  .sorted()
                  .toList());
    }
  }

  @Test
  void noTemplateReadsTheMessageBundle() throws IOException {
    try (Stream<Path> files = Files.list(FOLDER)) {
      files.forEach(
          file -> {
            try {
              assertThat(Files.readString(file)).as(file.toString()).doesNotContain("#{");
            } catch (IOException failure) {
              throw new IllegalStateException(failure);
            }
          });
    }
  }
}
