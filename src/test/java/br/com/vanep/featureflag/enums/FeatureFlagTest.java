package br.com.vanep.featureflag.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.togglz.core.metadata.enums.EnumFeatureMetaData;

class FeatureFlagTest {

  @Test
  void everyFlagIsOffByDefault() {
    assertThat(Arrays.stream(FeatureFlag.values()))
        .as("constitution rule 58: a flag must start off")
        .noneMatch(flag -> new EnumFeatureMetaData(flag).getDefaultFeatureState().isEnabled());
  }
}
