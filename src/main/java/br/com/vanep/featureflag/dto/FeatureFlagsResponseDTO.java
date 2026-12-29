package br.com.vanep.featureflag.dto;

import java.util.Map;

public record FeatureFlagsResponseDTO(Map<String, Boolean> flags) {}
