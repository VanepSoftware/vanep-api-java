package br.com.vanep.contracttemplate.service;

import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.exception.ContractTemplateChangedException;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.trip.service.TripService;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

@Service
public class ContractTemplateService {

  static final String FOLDER = "templates/contract/";
  static final String SUFFIX = ".html";

  private static final Logger log = LoggerFactory.getLogger(ContractTemplateService.class);
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

  private final ContractTemplateRepository templates;
  private final SpringTemplateEngine engine;

  public ContractTemplateService(ContractTemplateRepository templates) {
    this.templates = templates;
    this.engine = contractEngine();
  }

  @Transactional(readOnly = true)
  public ContractTemplateModel findPublished(ContractTemplateType type) {
    return templates
        .findByContractTypeAndStatus(type, ContractTemplateStatus.PUBLISHED)
        .orElseThrow(
            () -> {
              log.error("No published contract template of type {}", type);
              return new IllegalStateException("No published contract template of type " + type);
            });
  }

  public String renderHtml(ContractTemplateModel template, TermsSnapshot snapshot) {
    ensureUnchanged(template);
    Context context = new Context(PT_BR);
    context.setVariable("contract", snapshot);
    context.setVariable("zone", TripService.SERVICE_ZONE);
    return engine.process(templateName(template), context);
  }

  // A published text never changes: an edited or missing file would alter contracts generated from
  // now on without changing the version they record, so it generates nothing.
  public void ensureUnchanged(ContractTemplateModel template) {
    templateName(template);
    String actual;
    try {
      actual = sha256Of(template.getResourcePath());
    } catch (UncheckedIOException missing) {
      log.error(
          "Contract template {} v{} at {} could not be read",
          template.getContractType(),
          template.getVersion(),
          template.getResourcePath(),
          missing);
      throw new ContractTemplateChangedException(template.getContractType(), template.getVersion());
    }
    if (!actual.equals(template.getBodySha256())) {
      log.error(
          "Contract template {} v{} at {} does not match its registered SHA-256",
          template.getContractType(),
          template.getVersion(),
          template.getResourcePath());
      throw new ContractTemplateChangedException(template.getContractType(), template.getVersion());
    }
  }

  String templateName(ContractTemplateModel template) {
    String path = template.getResourcePath();
    if (path == null
        || !path.startsWith(FOLDER)
        || !path.endsWith(SUFFIX)
        || path.contains("..")
        || path.contains("\\")) {
      throw new IllegalStateException("Contract template outside " + FOLDER + ": " + path);
    }
    String name = path.substring(FOLDER.length(), path.length() - SUFFIX.length());
    if (name.isBlank()) {
      throw new IllegalStateException("Contract template outside " + FOLDER + ": " + path);
    }
    return name;
  }

  static String sha256Of(String resourcePath) {
    try (InputStream content = new ClassPathResource(resourcePath).getInputStream()) {
      return Sha256.hexOf(content.readAllBytes());
    } catch (IOException failure) {
      throw new UncheckedIOException(
          "Could not read the contract template " + resourcePath, failure);
    }
  }

  // Its own engine, limited to the contract folder, so a contract never reaches the e-mail
  // templates nor a message bundle whose later edit would change a published text.
  static SpringTemplateEngine contractEngine() {
    ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix(FOLDER);
    resolver.setSuffix(SUFFIX);
    resolver.setTemplateMode(TemplateMode.HTML);
    resolver.setCharacterEncoding("UTF-8");
    resolver.setCheckExistence(true);
    SpringTemplateEngine engine = new SpringTemplateEngine();
    engine.setTemplateResolver(resolver);
    return engine;
  }
}
