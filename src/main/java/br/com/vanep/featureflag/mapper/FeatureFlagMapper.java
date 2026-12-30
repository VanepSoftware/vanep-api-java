package br.com.vanep.featureflag.mapper;

import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.dto.FeatureFlagSettingResponseDTO;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.togglz.core.Feature;
import org.togglz.core.activation.GradualActivationStrategy;
import org.togglz.core.activation.UsernameActivationStrategy;
import org.togglz.core.repository.FeatureState;
import org.togglz.core.util.Strings;

@Component
public class FeatureFlagMapper {

  public FeatureFlagSettingResponseDTO toResponse(FeatureState state) {
    String percentage = state.getParameter(GradualActivationStrategy.PARAM_PERCENTAGE);
    String userTokens = state.getParameter(UsernameActivationStrategy.PARAM_USERS);
    return new FeatureFlagSettingResponseDTO(
        state.getFeature().name(),
        state.isEnabled(),
        percentage == null ? null : Integer.valueOf(percentage),
        userTokens == null ? List.of() : Strings.splitAndTrim(userTokens, ","));
  }

  public FeatureState toState(Feature flag, FeatureFlagSettingRequestDTO request) {
    FeatureState state = new FeatureState(flag, request.enabled());
    if (request.percentage() != null) {
      state.setStrategyId(GradualActivationStrategy.ID);
      state.setParameter(
          GradualActivationStrategy.PARAM_PERCENTAGE, request.percentage().toString());
    }
    if (request.userTokens() != null) {
      state.setStrategyId(UsernameActivationStrategy.ID);
      state.setParameter(
          UsernameActivationStrategy.PARAM_USERS,
          request.userTokens().stream().distinct().collect(Collectors.joining(",")));
    }
    return state;
  }
}
