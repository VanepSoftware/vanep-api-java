package br.com.vanep.contractreadiness.service;

import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contractreadiness.dto.ContractReadinessClientDTO;
import br.com.vanep.contractreadiness.dto.ContractReadinessDependentDTO;
import br.com.vanep.contractreadiness.dto.ContractReadinessMissingDTO;
import br.com.vanep.contractreadiness.dto.ContractReadinessResponseDTO;
import br.com.vanep.contractreadiness.dto.ContractedSlotResponseDTO;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractReadinessService {

  private final UserService users;
  private final ClientRepository clients;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final ContractItemRepository contractItems;
  private final ContractReadinessPolicy policy;
  private final Clock clock;

  public ContractReadinessService(
      UserService users,
      ClientRepository clients,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      ContractItemRepository contractItems,
      ContractReadinessPolicy policy,
      Clock clock) {
    this.users = users;
    this.clients = clients;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.contractItems = contractItems;
    this.policy = policy;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public ContractReadinessResponseDTO findReadiness(
      String callerUid, List<String> dependentTokens) {
    UserModel caller = users.requireByTokenAndType(callerUid, UserType.CLIENT);
    List<String> tokens =
        dependentTokens == null ? List.of() : dependentTokens.stream().distinct().toList();
    List<DependentModel> chosen =
        tokens.isEmpty() ? List.of() : requireOwnDependents(caller, tokens);
    List<ContractReadinessMissingDTO> missing =
        policy.findMissing(toClientData(caller), toDependentData(chosen));
    return new ContractReadinessResponseDTO(
        missing.isEmpty(), missing, findContractedSlots(chosen));
  }

  public boolean isReady(
      UserModel caller,
      List<DependentModel> dependents,
      List<DependentSchoolDayModel> dependentSchoolDays) {
    return findMissing(caller, dependents, dependentSchoolDays).isEmpty();
  }

  public List<ContractReadinessMissingDTO> findMissing(
      UserModel caller,
      List<DependentModel> dependents,
      List<DependentSchoolDayModel> dependentSchoolDays) {
    return policy.findMissing(
        toClientData(caller), toDependentData(dependents, dependentSchoolDays));
  }

  private ContractReadinessClientDTO toClientData(UserModel caller) {
    return new ContractReadinessClientDTO(
        caller.getDocument(), caller.getPhone(), caller.getAddressId());
  }

  private List<ContractedSlotResponseDTO> findContractedSlots(List<DependentModel> chosen) {
    if (chosen.isEmpty()) {
      return List.of();
    }
    Map<Long, String> tokensById =
        chosen.stream()
            .collect(
                Collectors.toMap(
                    dependent -> dependent.getId(), dependent -> dependent.getToken()));
    return contractItems
        .findContractedSlotsOfDependents(
            chosen.stream().map(dependent -> dependent.getId()).toList(),
            ContractStatus.SIGNED_AND_NOT_ENDED,
            today())
        .stream()
        .map(
            slot ->
                new ContractedSlotResponseDTO(
                    Objects.requireNonNull(tokensById.get(slot.dependentId())),
                    slot.weekday(),
                    slot.leg(),
                    slot.endsOn()))
        .sorted(
            Comparator.comparing((ContractedSlotResponseDTO slot) -> slot.dependentToken())
                .thenComparing(slot -> slot.weekday())
                .thenComparing(slot -> slot.leg())
                .thenComparing(slot -> slot.endsOn()))
        .toList();
  }

  private LocalDate today() {
    return LocalDate.now(clock.withZone(TripService.SERVICE_ZONE));
  }

  private List<ContractReadinessDependentDTO> toDependentData(List<DependentModel> chosen) {
    if (chosen.isEmpty()) {
      return List.of();
    }
    return toDependentData(
        chosen,
        schoolDays.findByDependentIdIn(
            chosen.stream().map(dependent -> dependent.getId()).toList()));
  }

  private List<ContractReadinessDependentDTO> toDependentData(
      List<DependentModel> chosen, List<DependentSchoolDayModel> dependentSchoolDays) {
    Map<Long, List<DayOfWeek>> weekdaysByDependent =
        dependentSchoolDays.stream()
            .collect(
                Collectors.groupingBy(
                    day -> day.getDependentId(),
                    Collectors.mapping(day -> day.getWeekday(), Collectors.toList())));
    return chosen.stream()
        .map(
            dependent ->
                new ContractReadinessDependentDTO(
                    dependent.getToken(),
                    dependent.getBirthDate(),
                    dependent.getSchoolId(),
                    dependent.getAddressId(),
                    weekdaysByDependent.getOrDefault(dependent.getId(), List.of())))
        .toList();
  }

  private List<DependentModel> requireOwnDependents(UserModel caller, List<String> tokens) {
    Long clientId =
        clients
            .findByUserId(caller.getId())
            .map(client -> client.getId())
            .orElseThrow(() -> ApiProblemException.notFound("client.profile.not_found"));
    Map<String, DependentModel> byToken =
        dependents.findByTokenInAndClientId(tokens, clientId).stream()
            .collect(Collectors.toMap(dependent -> dependent.getToken(), dependent -> dependent));
    if (byToken.size() < tokens.size()) {
      throw ApiProblemException.notFound("dependent.not_found");
    }
    return tokens.stream().map(token -> byToken.get(token)).toList();
  }
}
