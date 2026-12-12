package br.com.vanep.signature.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

public record AutentiqueResponseDTO(Data data, List<Error> errors) {

  public boolean hasErrors() {
    return errors != null && !errors.isEmpty();
  }

  public boolean isDocumentNotFound() {
    return hasErrors()
        && errors.stream()
            .anyMatch(error -> error != null && "document_not_found".equals(error.message()));
  }

  public Set<Integer> findInvalidSignerIndexes() {
    if (!hasErrors()) {
      return Set.of();
    }
    return errors.stream()
        .flatMap(error -> error.findInvalidSignerIndexes().stream())
        .collect(Collectors.toUnmodifiableSet());
  }

  public String describeErrors() {
    if (!hasErrors()) {
      return "";
    }
    return Error.truncate(
        errors.stream().map(error -> error.describe()).collect(Collectors.joining("; ")));
  }

  public record Error(String message, @Nullable JsonNode extensions) {

    private static final Pattern SIGNER_EMAIL_FIELD =
        Pattern.compile("^signers\\.(\\d{1,6})\\.email$");
    private static final int MAX_DETAIL_LENGTH = 500;

    public Set<Integer> findInvalidSignerIndexes() {
      JsonNode validation = validationNode();
      if (validation == null) {
        return Set.of();
      }
      Set<Integer> indexes = new LinkedHashSet<>();
      for (Map.Entry<String, JsonNode> entry : validation.properties()) {
        Matcher matcher = SIGNER_EMAIL_FIELD.matcher(entry.getKey());
        if (matcher.matches() && hasReason(entry.getValue())) {
          indexes.add(Integer.parseInt(matcher.group(1)));
        }
      }
      return Set.copyOf(indexes);
    }

    public String describe() {
      String text = message == null || message.isBlank() ? "error" : message;
      String detail = describeExtensions();
      if (detail == null || detail.isBlank()) {
        return truncate(text);
      }
      return truncate(text + " (" + detail + ")");
    }

    @Nullable JsonNode validationNode() {
      if (extensions == null || !extensions.isObject()) {
        return null;
      }
      JsonNode validation = extensions.get("validation");
      return validation != null && validation.isObject() ? validation : null;
    }

    @Nullable String describeExtensions() {
      if (extensions == null || extensions.isNull() || extensions.isMissingNode()) {
        return null;
      }
      JsonNode validation = validationNode();
      if (validation != null && !validation.isEmpty()) {
        return validation.properties().stream()
            .map(entry -> entry.getKey() + ": " + formatReasons(entry.getValue()))
            .collect(Collectors.joining("; "));
      }
      return extensions.toString();
    }

    static boolean hasReason(JsonNode value) {
      if (value.isArray()) {
        return !value.isEmpty();
      }
      return value.isString() ? !value.asString().isBlank() : !value.isNull();
    }

    static String formatReasons(JsonNode reasons) {
      if (reasons.isArray()) {
        List<String> items = new ArrayList<>();
        for (JsonNode item : reasons) {
          items.add(item.isString() ? item.asString() : item.toString());
        }
        return String.join(", ", items);
      }
      return reasons.isString() ? reasons.asString() : reasons.toString();
    }

    static String truncate(String text) {
      return text.length() <= MAX_DETAIL_LENGTH
          ? text
          : text.substring(0, MAX_DETAIL_LENGTH) + "...";
    }
  }

  public record Data(
      Document createDocument,
      Document updateDocument,
      Document document,
      DocumentPage documents,
      Link createLinkToSignature) {}

  public record DocumentPage(
      @JsonProperty("has_more_pages") Boolean hasMorePages, List<Document> data) {}

  public record Document(
      String id,
      String name,
      Boolean sandbox,
      @JsonProperty("created_at") Instant createdAt,
      @JsonProperty("deadline_at") Instant deadlineAt,
      List<Signature> signatures,
      Files files) {

    // The account owner appears as an extra signature without action when they are not a signer.
    public List<Signature> findSigners() {
      if (signatures == null) {
        return List.of();
      }
      return signatures.stream().filter(signature -> signature.action() != null).toList();
    }

    public boolean isSignedByEveryone() {
      List<Signature> signers = findSigners();
      return !signers.isEmpty()
          && signers.stream()
              .allMatch(signer -> signer.signed() != null && signer.signed().createdAt() != null);
    }

    public boolean isRejected() {
      return findSigners().stream().anyMatch(signer -> signer.rejected() != null);
    }
  }

  public record Signature(
      @JsonProperty("public_id") String publicId,
      String email,
      Action action,
      Link link,
      Event signed,
      Event rejected) {}

  public record Action(String name) {}

  public record Link(@JsonProperty("short_link") String shortLink) {}

  public record Event(@JsonProperty("created_at") Instant createdAt) {}

  public record Files(String signed, String certified) {}
}
