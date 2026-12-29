package br.com.vanep.featureflag.service;

import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.dto.FeatureFlagSettingResponseDTO;
import br.com.vanep.featureflag.dto.FeatureFlagsResponseDTO;
import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.mapper.FeatureFlagMapper;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.togglz.core.Feature;
import org.togglz.core.manager.FeatureManager;
import org.togglz.core.repository.FeatureState;
import org.togglz.core.user.SimpleFeatureUser;

@Service
public class FeatureFlagService {

  private static final Logger log = LoggerFactory.getLogger(FeatureFlagService.class);

  private final FeatureManager manager;
  private final FeatureFlagMapper mapper;
  private final List<FeatureFlagActivationGuard> activationGuards;

  public FeatureFlagService(
      FeatureManager manager,
      FeatureFlagMapper mapper,
      List<FeatureFlagActivationGuard> activationGuards) {
    this.manager = manager;
    this.mapper = mapper;
    this.activationGuards = activationGuards;
  }

  // Reading a flag may take a second connection while holding the cache lock: inside a transaction,
  // concurrent callers can exhaust the pool.
  @Transactional(propagation = Propagation.NEVER)
  public boolean isEnabled(FeatureFlag flag) {
    return isEnabled((Feature) flag);
  }

  @Transactional(propagation = Propagation.NEVER)
  public boolean isEnabledFor(FeatureFlag flag, String userUid) {
    return isEnabledFor((Feature) flag, userUid);
  }

  @Transactional(propagation = Propagation.NEVER)
  public void requireEnabled(FeatureFlag flag) {
    requireEnabled((Feature) flag);
  }

  boolean isEnabled(Feature flag) {
    return manager.isActive(flag);
  }

  boolean isEnabledFor(Feature flag, String userUid) {
    FeatureState state = manager.getFeatureState(flag);
    if (!state.isEnabled()) {
      return false;
    }
    String strategyId = state.getStrategyId();
    if (strategyId == null || strategyId.isEmpty()) {
      return true;
    }
    return manager.getActivationStrategies().stream()
        .filter(strategy -> strategy.getId().equalsIgnoreCase(strategyId))
        .findFirst()
        .filter(strategy -> strategy.isActive(state, new SimpleFeatureUser(userUid, false)))
        .isPresent();
  }

  void requireEnabled(Feature flag) {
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
    if (request.percentage() != null && request.userTokens() != null) {
      throw ApiProblemException.badRequest("feature_flag.rollout.conflict");
    }
    FeatureState state = mapper.toState(flag, request);
    if (state.isEnabled()) {
      ensureCanBeEnabled(flag);
    }
    manager.setFeatureState(state);
    FeatureFlagSettingResponseDTO saved = mapper.toResponse(state);
    log.info(
        "Feature flag {} set to enabled={} strategy={} percentage={} users={} by {}.",
        saved.name(),
        saved.enabled(),
        state.getStrategyId(),
        saved.percentage(),
        saved.userTokens().size(),
        callerUid);
    return saved;
  }

  public void ensureEnabledFlagsAreConfigured() {
    manager.getFeatures().stream()
        .filter(flag -> manager.getFeatureState(flag).isEnabled())
        .forEach(this::ensureStillConfigured);
  }

  void ensureStillConfigured(Feature flag) {
    try {
      ensureCanBeEnabled(flag);
    } catch (ApiProblemException problem) {
      throw new IllegalStateException(
          "Feature flag " + flag.name() + " is on without its configuration: " + problem.getCode(),
          problem);
    }
  }

  void ensureCanBeEnabled(Feature flag) {
    activationGuards.stream()
        .filter(guard -> guard.flag() == flag)
        .forEach(guard -> guard.ensureCanBeEnabled());
  }

  Feature requireByName(String name) {
    return manager.getFeatures().stream()
        .filter(flag -> flag.name().equals(name))
        .findFirst()
        .orElseThrow(() -> ApiProblemException.notFound("feature_flag.not_found"));
  }
}
