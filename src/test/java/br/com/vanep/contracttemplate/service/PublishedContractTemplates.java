package br.com.vanep.contracttemplate.service;

import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import java.time.Instant;
import java.util.List;

// The registry the migrations insert: a new version adds a row here and in its migration.
public final class PublishedContractTemplates {

  public record Entry(ContractTemplateType type, int version, String resourcePath, String sha256) {}

  public static final List<Entry> ALL =
      List.of(
          new Entry(
              ContractTemplateType.CONTRACT,
              1,
              "templates/contract/contract-v1.html",
              "0e99305132b26a434ae7e5a9111a919d87f5395dbcea6902ceebbb1b1ffa5918"));

  private PublishedContractTemplates() {}

  public static ContractTemplateModel contractV1() {
    Entry entry = ALL.getFirst();
    ContractTemplateModel template = new ContractTemplateModel();
    template.setContractType(entry.type());
    template.setVersion(entry.version());
    template.setStatus(ContractTemplateStatus.PUBLISHED);
    template.setResourcePath(entry.resourcePath());
    template.setBodySha256(entry.sha256());
    template.setPublishedAt(Instant.parse("2026-11-25T00:00:00Z"));
    return template;
  }
}
