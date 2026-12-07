package br.com.vanep.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class MessagesParityTest {

  private static final List<Pattern> ERROR_KEY_PATTERNS =
      List.of(
          Pattern.compile(
              "ApiProblemException\\.\\w+\\(\\s*(?:HttpStatus\\.\\w+\\s*,\\s*)?\"([a-z0-9_.]+)\""),
          Pattern.compile("super\\(\\s*HttpStatus\\.\\w+\\s*,\\s*\"([a-z0-9_.]+)\""),
          Pattern.compile(
              "handleProblem\\(\\s*[^,]+,\\s*HttpStatus\\.\\w+\\s*,\\s*\"([a-z0-9_.]+)\""));

  @Test
  void englishAndPortugueseBundlesHaveIdenticalKeysAndNoDuplicates() throws IOException {
    Bundle en = readBundle("messages.properties");
    Bundle ptBr = readBundle("messages_pt_BR.properties");

    assertThat(en.duplicates()).as("Duplicate keys in messages.properties").isEmpty();
    assertThat(ptBr.duplicates()).as("Duplicate keys in messages_pt_BR.properties").isEmpty();
    assertThat(ptBr.keys())
        .as("Keys in messages_pt_BR.properties vs messages.properties")
        .containsExactlyInAnyOrderElementsOf(en.keys());
  }

  @Test
  void allErrorKeysInMainSourcesExistInBothMessageBundles() throws IOException {
    Path srcMainJava = Path.of("src/main/java");
    assertThat(srcMainJava).isDirectory();

    Set<String> enKeys = readBundle("messages.properties").keys();
    Set<String> ptKeys = readBundle("messages_pt_BR.properties").keys();
    Set<String> missing = new LinkedHashSet<>();

    try (Stream<Path> files = Files.walk(srcMainJava)) {
      List<Path> javaFiles =
          files.filter(path -> path.toString().endsWith(".java")).sorted().toList();
      for (Path file : javaFiles) {
        String source = Files.readString(file, StandardCharsets.UTF_8);
        for (Pattern pattern : ERROR_KEY_PATTERNS) {
          Matcher matcher = pattern.matcher(source);
          while (matcher.find()) {
            String key = matcher.group(1);
            if (!enKeys.contains(key)) {
              missing.add(file + " missing in messages.properties: " + key);
            }
            if (!ptKeys.contains(key)) {
              missing.add(file + " missing in messages_pt_BR.properties: " + key);
            }
          }
        }
      }
    }

    assertThat(missing).as("Missing i18n keys referenced by error calls").isEmpty();
  }

  private static Bundle readBundle(String path) throws IOException {
    String content = new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    Map<String, Integer> counts = new LinkedHashMap<>();
    Set<String> keys = new LinkedHashSet<>();
    for (String rawLine : content.split("\\R")) {
      String line = rawLine.strip();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      int eq = line.indexOf('=');
      if (eq > 0) {
        String key = line.substring(0, eq).strip();
        keys.add(key);
        counts.merge(key, 1, Integer::sum);
      }
    }
    List<String> duplicates =
        counts.entrySet().stream()
            .filter(entry -> entry.getValue() > 1)
            .map(Map.Entry::getKey)
            .toList();
    return new Bundle(keys, duplicates);
  }

  private record Bundle(Set<String> keys, List<String> duplicates) {}
}
