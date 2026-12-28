package br.com.vanep.featureflag.service;

import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.dto.FeatureFlagSettingResponseDTO;
import br.com.vanep.featureflag.dto.FeatureFlagsResponseDTO;
import br.com.vanep.featureflag.mapper.FeatureFlagMapper;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.togglz.core.Feature;
import org.togglz.core.manager.FeatureManager;
import org.togglz.core.repository.FeatureState;

@Service
public class FeatureFlagService {

  private static final Logger log = LoggerFactory.getLogger(FeatureFlagService.class);

  private final FeatureManager manager;
  private final FeatureFlagMapper mapper;

  public FeatureFlagService(FeatureManager manager, FeatureFlagMapper mapper) {
    this.manager = manager;
    this.mapper = mapper;
  }

  public boolean isEnabled(Feature flag) {
    return manager.isActive(flag);
  }

  public void requireEnabled(Feature flag) {
    if (!isEnabled(flag)) {
      throw ApiProblemException.notFound("feature_flag.disabled");
    }
  }

  public FeatureFlagsResponseDTO findForCaller() {
    Map<String, Boolean> flags = new TreeMap<>();
    manager.getFeatures().forEach(flag -> flags.put(flag.name(), isEnabled(flag)));
    return new FeatureFlagsResponseDTO(flags);
  }

  public List<FeatureFlagSettingResponseDTO> findSettings() {
    return manager.getFeatures().stream()
        .map(manager::getFeatureState)
        .map(mapper::toResponse)
        .toList();
  }

  public FeatureFlagSettingResponseDTO updateSetting(
      String name, FeatureFlagSettingRequestDTO request, String callerUid) {
    Feature flag = requireByName(name);
    if (request.percentage() != null
        && request.userTokens() != null
        && !request.userTokens().isEmpty()) {
      throw ApiProblemException.badRequest("feature_flag.rollout.conflict");
    }
    FeatureState state = mapper.toState(flag, request);
    manager.setFeatureState(state);
    log.info(
        "Feature flag {} set to enabled={} strategy={} by {}.",
        flag.name(),
        state.isEnabled(),
        state.getStrategyId(),
        callerUid);
    return mapper.toResponse(state);
  }

  Feature requireByName(String name) {
    return manager.getFeatures().stream()
        .filter(flag -> flag.name().equals(name))
        .findFirst()
        .orElseThrow(() -> ApiProblemException.notFound("feature_flag.not_found"));
  }
}
