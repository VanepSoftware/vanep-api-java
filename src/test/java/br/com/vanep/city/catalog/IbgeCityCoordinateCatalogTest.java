package br.com.vanep.city.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IbgeCityCoordinateCatalogTest {

  private static InputStream csv(String content) {
    return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void loadsBrasiliaFromPackagedCatalog() {
    Map<String, IbgeCityCoordinateCatalog.Coordinate> coordinates =
        IbgeCityCoordinateCatalog.load();

    assertThat(coordinates.get("5300108").latitude()).isEqualByComparingTo("-15.784300");
    assertThat(coordinates.get("5300108").longitude()).isEqualByComparingTo("-47.908100");
  }

  @Test
  void packagedCatalogCoversEveryMunicipalityInSeedDump() throws Exception {
    Map<String, IbgeCityCoordinateCatalog.Coordinate> coordinates =
        IbgeCityCoordinateCatalog.load();
    List<String> missing = new ArrayList<>();
    try (InputStream dump =
        getClass().getClassLoader().getResourceAsStream("seed/ibge-municipalities.json")) {
      for (JsonNode municipality : new ObjectMapper().readTree(dump)) {
        String ibgeCode = municipality.path("id").asText();
        if (!coordinates.containsKey(ibgeCode)) {
          missing.add(ibgeCode);
        }
      }
    }

    assertThat(missing).isEmpty();
  }

  @Test
  void readsPartialCatalogWithoutRequiringFixedSize() {
    Map<String, IbgeCityCoordinateCatalog.Coordinate> coordinates =
        IbgeCityCoordinateCatalog.read(
            csv("ibge_code,latitude,longitude\n5300108,-15.784300,-47.908100\n"));

    assertThat(coordinates).containsOnlyKeys("5300108");
  }

  @Test
  void rejectsInvalidHeader() {
    assertThatThrownBy(() -> IbgeCityCoordinateCatalog.read(csv("code,lat,lng\n")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("invalid header");
  }

  @Test
  void rejectsRowWithWrongColumnCount() {
    assertThatThrownBy(
            () ->
                IbgeCityCoordinateCatalog.read(
                    csv("ibge_code,latitude,longitude\n5300108,-15.784300\n")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("invalid row");
  }

  @Test
  void rejectsDuplicateCode() {
    assertThatThrownBy(
            () ->
                IbgeCityCoordinateCatalog.read(
                    csv(
                        "ibge_code,latitude,longitude\n"
                            + "5300108,-15.784300,-47.908100\n"
                            + "5300108,-15.784300,-47.908100\n")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("duplicate code");
  }

  @Test
  void rejectsNonNumericCoordinate() {
    assertThatThrownBy(
            () ->
                IbgeCityCoordinateCatalog.read(
                    csv("ibge_code,latitude,longitude\n5300108,north,-47.908100\n")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Failed to read");
  }
}
