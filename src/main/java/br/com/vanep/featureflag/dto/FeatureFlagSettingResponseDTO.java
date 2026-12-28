package br.com.vanep.featureflag.dto;

import java.util.List;
import org.jspecify.annotations.Nullable;

public record FeatureFlagSettingResponseDTO(
    String name, boolean enabled, @Nullable Integer percentage, List<String> userTokens) {}
