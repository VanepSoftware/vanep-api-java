package br.com.vanep.featureflag.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record FeatureFlagSettingRequestDTO(
    @NotNull(message = "{feature_flag.enabled.required}") Boolean enabled,
    @Min(value = 1, message = "{feature_flag.percentage.invalid}")
        @Max(value = 100, message = "{feature_flag.percentage.invalid}")
        @Nullable Integer percentage,
    @Size(min = 1, message = "{feature_flag.user_tokens.empty}")
        @Size(max = 100, message = "{feature_flag.user_tokens.too_many}")
        @Nullable
            List<
                @NotNull(message = "{feature_flag.user_tokens.invalid}")
                @Pattern(regexp = "[\\w-]{1,64}", message = "{feature_flag.user_tokens.invalid}")
                String>
            userTokens) {

  /** A misspelled rollout field must not be dropped: the flag would go on for everyone. */
  @JsonAnySetter
  void rejectUnknownField(String name, @Nullable Object value) {
    throw new IllegalArgumentException("Unknown feature flag setting field: " + name);
  }
}
