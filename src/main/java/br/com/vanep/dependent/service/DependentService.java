package br.com.vanep.dependent.service;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.dto.DependentAddressRequestDTO;
import br.com.vanep.address.service.AddressService;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.contract.dto.DependentContractDTO;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.dependent.dto.DependentCreateDTO;
import br.com.vanep.dependent.dto.DependentResponseDTO;
import br.com.vanep.dependent.dto.DependentSchoolDTO;
import br.com.vanep.dependent.dto.DependentSchoolDayRequestDTO;
import br.com.vanep.dependent.dto.DependentSchoolDayResponseDTO;
import br.com.vanep.dependent.dto.DependentSchoolDaysRequestDTO;
import br.com.vanep.dependent.dto.DependentUpdateDTO;
import br.com.vanep.dependent.mapper.DependentMapper;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.dependentguardian.dto.DependentGuardianAccessDTO;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository.SharedDependentRow;
import br.com.vanep.dependentguardian.service.DependentGuardianService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.validation.CpfValidator;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class DependentService {

  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final ClientRepository clients;
  private final SchoolRepository schools;
  private final UserRepository users;
  private final DependentMapper mapper;
  private final AddressService addressService;
  private final DependentGuardianService guardianService;
  private final ContractService contractService;

  public DependentService(
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      ClientRepository clients,
      SchoolRepository schools,
      UserRepository users,
      DependentMapper mapper,
      AddressService addressService,
      DependentGuardianService guardianService,
      ContractService contractService) {
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.clients = clients;
    this.schools = schools;
    this.users = users;
    this.mapper = mapper;
    this.addressService = addressService;
    this.guardianService = guardianService;
    this.contractService = contractService;
  }

  @Transactional
  public DependentResponseDTO create(Jwt jwt, DependentCreateDTO dto) {
    Long clientId = resolveClientIdForCreate(jwt, dto);
    String document = normalizeDocument(dto.getDocument());
    assertDocumentAvailable(document, null);

    DependentModel model = mapper.toModel(dto, clientId);
    model.setDocument(document);
    applySchoolOnCreate(dto.getSchoolToken(), model);

    DependentModel saved = dependents.save(model);
    if (dto.getAddress() != null) {
      addressService.upsertForDependent(saved.getId(), dto.getAddress());
      saved = requireById(saved.getId());
    }
    return toResponse(saved);
  }

  @Transactional(readOnly = true)
  public List<DependentResponseDTO> list(Jwt jwt) {
    if (isAdmin(jwt)) {
      return toResponses(dependents.findAll());
    }
    Long clientId = resolveClientIdForClient(jwt);
    return toResponses(dependents.findByClientId(clientId));
  }

  @Transactional(readOnly = true)
  public DependentResponseDTO getByToken(Jwt jwt, String token) {
    DependentModel model = requireByToken(token);
    DependentGuardianModel guardian = findGuardianOrAssertOwnership(jwt, model);
    DependentResponseDTO response = toResponse(model);
    if (guardian == null) {
      return response;
    }
    return response.withGuardianAccess(
        DependentGuardianAccessDTO.of(guardian, ownerNameOf(model.getClientId())));
  }

  @Transactional(readOnly = true)
  public List<DependentResponseDTO> listShared(Jwt jwt) {
    Long clientId = resolveClientIdForClient(jwt);
    List<SharedDependentRow> rows = guardianService.findSharedWith(clientId);
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, DependentModel> modelsById =
        dependents
            .findAllById(rows.stream().map(row -> row.getGuardian().getDependentId()).toList())
            .stream()
            .collect(Collectors.toMap(model -> model.getId(), model -> model));
    // The query joins the active dependent, so every row has its model; the order is the query's.
    List<DependentModel> models =
        rows.stream().map(row -> modelsById.get(row.getGuardian().getDependentId())).toList();
    List<DependentResponseDTO> responses = toResponses(models);
    return IntStream.range(0, rows.size())
        .mapToObj(
            index ->
                responses
                    .get(index)
                    .withGuardianAccess(
                        DependentGuardianAccessDTO.of(
                            rows.get(index).getGuardian(), rows.get(index).getOwnerName())))
        .toList();
  }

  @Transactional
  public DependentResponseDTO update(Jwt jwt, String token, DependentUpdateDTO dto) {
    DependentModel model = lockByToken(token);
    DependentGuardianModel guardian = findGuardianOrAssertOwnership(jwt, model);
    if (guardian != null) {
      assertGuardianMay(guardian.isCanEditDetails());
      // The CPF and "is me" describe who the child is: only the owner changes them.
      if (dto.document().isPresent() || dto.isSelf().isPresent()) {
        throw ApiProblemException.forbidden("dependent_guardian.owner_only_field");
      }
    }
    if (dto.schoolToken().isPresent() || dto.address().isPresent()) {
      ensureNoOpenContract(model);
    }
    applyScalarMerge(dto, model);

    DependentModel saved = dependents.save(model);
    if (dto.address().isPresent()) {
      applyAddressMerge(saved.getId(), dto.address().get());
      saved = requireById(saved.getId());
    }
    return toResponse(saved);
  }

  @Transactional
  public void delete(Jwt jwt, String token) {
    DependentModel model = lockActiveForAccess(jwt, token);
    ensureNoOpenContract(model);
    ensureNoOpenNegotiation(model);
    guardianService.removeOfDeletedDependent(model);
    addressService.clearForDependent(model.getId());
    // Hibernate drops pending updates of an entity it is about to delete, so the cleared
    // address_id is written first; otherwise the restored dependent points to a removed address.
    dependents.flush();
    dependents.delete(model);
    dependents.flush();
  }

  @Transactional
  public DependentResponseDTO restore(Jwt jwt, String token) {
    if (dependents.findByToken(token).isPresent()) {
      throw ApiProblemException.conflict("dependent.already_active");
    }

    Long clientId =
        dependents
            .findClientIdOfDeletedByToken(token)
            .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
    assertOwnership(jwt, clientId);

    dependents.restoreByToken(token);
    DependentModel restored =
        dependents
            .findByToken(token)
            .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
    return toResponse(restored);
  }

  @Transactional(readOnly = true)
  public DependentContractDTO findContract(Jwt jwt, String token) {
    DependentModel dependent = requireByToken(token);
    DependentGuardianModel guardian = findGuardianOrAssertOwnership(jwt, dependent);
    if (guardian != null) {
      assertGuardianMay(guardian.isCanViewContract());
    }
    return contractService
        .findInForceOfDependent(dependent.getId())
        .orElseThrow(() -> ApiProblemException.notFound("dependent.contract.not_found"));
  }

  @Transactional(readOnly = true)
  public List<DependentSchoolDayResponseDTO> findSchoolDays(Jwt jwt, String token) {
    DependentModel dependent = requireByToken(token);
    findGuardianOrAssertOwnership(jwt, dependent);
    return mapper.toSchoolDayResponses(schoolDays.findByDependentId(dependent.getId()));
  }

  @Transactional
  public List<DependentSchoolDayResponseDTO> replaceSchoolDays(
      Jwt jwt, String token, DependentSchoolDaysRequestDTO request) {
    DependentModel dependent = lockByToken(token);
    DependentGuardianModel guardian = findGuardianOrAssertOwnership(jwt, dependent);
    if (guardian != null) {
      assertGuardianMay(guardian.isCanEditSchoolDays());
    }
    ensureNoOpenContract(dependent);
    ensureDistinctWeekdays(request.days());

    schoolDays.deleteAll(schoolDays.findByDependentId(dependent.getId()));
    // Soft deletes run after inserts on flush; flushing first frees the weekdays held by the
    // partial unique index.
    schoolDays.flush();
    List<DependentSchoolDayModel> replaced =
        schoolDays.saveAll(
            request.days().stream()
                .map(day -> mapper.toSchoolDayModel(dependent.getId(), day))
                .toList());
    return mapper.toSchoolDayResponses(replaced);
  }

  void ensureNoOpenContract(DependentModel dependent) {
    if (dependents.existsInOpenContract(dependent.getId())) {
      throw ApiProblemException.unprocessable("dependent.open_contract");
    }
  }

  void ensureNoOpenNegotiation(DependentModel dependent) {
    if (dependents.existsInOpenServiceRequest(dependent.getId())) {
      throw ApiProblemException.unprocessable("dependent.open_negotiation");
    }
  }

  private void ensureDistinctWeekdays(List<DependentSchoolDayRequestDTO> days) {
    long distinctWeekdays = days.stream().map(day -> day.weekday()).distinct().count();
    if (distinctWeekdays < days.size()) {
      throw ApiProblemException.badRequest("dependent.school_days.weekday_duplicate");
    }
  }

  private void applyScalarMerge(DependentUpdateDTO dto, DependentModel model) {
    applyName(dto.name(), model);
    applyNullable(dto.birthDate(), model::setBirthDate);
    applyNullable(dto.gender(), model::setGender);
    applyDocument(dto.document(), model);
    applyNullable(dto.phone(), model::setPhone);
    applyNullable(dto.email(), model::setEmail);
    applyIsSelf(dto.isSelf(), model);
    applySchoolTokenMerge(dto.schoolToken(), model);
  }

  private void applyAddressMerge(Long dependentId, DependentAddressRequestDTO address) {
    if (address == null) {
      addressService.clearForDependent(dependentId);
      return;
    }
    addressService.upsertForDependent(dependentId, address);
  }

  private void applyName(JsonNullable<String> nameField, DependentModel model) {
    if (!nameField.isPresent()) {
      return;
    }
    String name = nameField.get();
    if (name == null || name.isBlank()) {
      throw ApiProblemException.badRequest("dependent.name.blank");
    }
    model.setName(name);
  }

  private <T> void applyNullable(JsonNullable<T> field, Consumer<T> setter) {
    if (field.isPresent()) {
      setter.accept(field.get());
    }
  }

  private void applyDocument(JsonNullable<String> documentField, DependentModel model) {
    if (!documentField.isPresent()) {
      return;
    }
    String document = normalizeDocument(documentField.get());
    if (document != null && !Objects.equals(document, model.getDocument())) {
      assertDocumentAvailable(document, model.getToken());
    }
    model.setDocument(document);
  }

  private @Nullable String normalizeDocument(String document) {
    return StringUtils.hasText(document) ? CpfValidator.normalize(document) : null;
  }

  private void applyIsSelf(JsonNullable<Boolean> field, DependentModel model) {
    if (!field.isPresent()) {
      return;
    }
    Boolean value = field.get();
    if (value == null) {
      throw ApiProblemException.badRequest("dependent.field.null");
    }
    model.setSelf(value);
  }

  private void applySchoolOnCreate(String schoolToken, DependentModel model) {
    if (schoolToken == null) {
      return;
    }
    model.setSchoolId(requireSchoolId(schoolToken));
  }

  private void applySchoolTokenMerge(JsonNullable<String> schoolToken, DependentModel model) {
    if (!schoolToken.isPresent()) {
      return;
    }
    String token = schoolToken.get();
    if (token == null) {
      model.setSchoolId(null);
      return;
    }
    model.setSchoolId(requireSchoolId(token));
  }

  private Long requireSchoolId(String schoolToken) {
    if (!StringUtils.hasText(schoolToken)) {
      throw ApiProblemException.badRequest("dependent.school_token.blank");
    }
    return schools
        .findByToken(schoolToken)
        .map(school -> school.getId())
        .orElseThrow(() -> ApiProblemException.notFound("school.not_found"));
  }

  private DependentModel requireByToken(String token) {
    return dependents
        .findByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
  }

  // Read access: the owner, an admin, or a secondary guardian the owner already approved.
  private @Nullable DependentGuardianModel findGuardianOrAssertOwnership(
      Jwt jwt, DependentModel model) {
    if (isAdmin(jwt)) {
      return null;
    }
    Long actorClientId = resolveClientIdForClient(jwt);
    if (actorClientId.equals(model.getClientId())) {
      return null;
    }
    return guardianService
        .findActive(model.getId(), actorClientId)
        .orElseThrow(() -> ApiProblemException.forbidden("dependent.forbidden"));
  }

  private @Nullable String ownerNameOf(Long clientId) {
    return clients.findById(clientId).map(client -> client.getUser().getName()).orElse(null);
  }

  // The row lock orders these writes against new requests and contracts for the dependent, and
  // two grid replacements against each other's inserts on the partial unique index.
  private DependentModel lockActiveForAccess(Jwt jwt, String token) {
    DependentModel model = lockByToken(token);
    assertOwnership(jwt, model.getClientId());
    return model;
  }

  // The owner's permission changes lock the same row, so guardian flags read after it are current.
  private DependentModel lockByToken(String token) {
    return dependents
        .lockByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
  }

  private static void assertGuardianMay(boolean allowed) {
    if (!allowed) {
      throw ApiProblemException.forbidden("dependent_guardian.permission.denied");
    }
  }

  private DependentModel requireById(Long id) {
    return dependents
        .findById(id)
        .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
  }

  private DependentResponseDTO toResponse(DependentModel model) {
    return mapper.toResponse(
        model,
        resolveClientToken(model.getClientId()),
        toSchoolDto(model.getSchoolId()),
        addressService.toResponseOrNull(model.getAddressId()));
  }

  private List<DependentResponseDTO> toResponses(List<DependentModel> models) {
    Map<Long, String> clientTokens = clientTokensById(models);
    Map<Long, SchoolModel> schoolsById = schoolsById(models);
    Map<Long, AddressResponseDTO> addresses =
        addressService.toResponsesByIds(addressIdsOf(models, schoolsById.values()));
    return models.stream()
        .map(
            model ->
                mapper.toResponse(
                    model,
                    clientTokens.get(model.getClientId()),
                    schoolDtoFor(model, schoolsById, addresses),
                    addressOf(model.getAddressId(), addresses)))
        .toList();
  }

  static @Nullable List<Long> addressIdsOf(
      List<DependentModel> models, Collection<SchoolModel> schools) {
    return Stream.concat(
            models.stream().map(dependent -> dependent.getAddressId()),
            schools.stream().map(school -> school.getAddressId()))
        .filter(Objects::nonNull)
        .distinct()
        .toList();
  }

  static @Nullable AddressResponseDTO addressOf(
      @Nullable Long addressId, Map<Long, AddressResponseDTO> addresses) {
    return addressId == null ? null : addresses.get(addressId);
  }

  private @Nullable DependentSchoolDTO schoolDtoFor(
      DependentModel model,
      Map<Long, SchoolModel> schoolsById,
      Map<Long, AddressResponseDTO> addresses) {
    Long schoolId = model.getSchoolId();
    if (schoolId == null) {
      return null;
    }
    SchoolModel school = schoolsById.get(schoolId);
    return school == null ? null : toSchoolDto(school, addressOf(school.getAddressId(), addresses));
  }

  private Map<Long, String> clientTokensById(List<DependentModel> models) {
    List<Long> clientIds = models.stream().map(model -> model.getClientId()).distinct().toList();
    if (clientIds.isEmpty()) {
      return Map.of();
    }
    return clients.findTokensByIdIn(clientIds).stream()
        .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
  }

  private String resolveClientToken(Long clientId) {
    return clients
        .findById(clientId)
        .map(client -> client.getToken())
        .orElseThrow(() -> ApiProblemException.notFound("client.not_found"));
  }

  private Map<Long, SchoolModel> schoolsById(List<DependentModel> models) {
    List<Long> schoolIds =
        models.stream()
            .map(dependent -> dependent.getSchoolId())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    if (schoolIds.isEmpty()) {
      return Map.of();
    }
    return schools.findAllById(schoolIds).stream()
        .collect(Collectors.toMap(school -> school.getId(), school -> school));
  }

  private @Nullable DependentSchoolDTO toSchoolDto(@Nullable Long schoolId) {
    if (schoolId == null) {
      return null;
    }
    return schools
        .findById(schoolId)
        .map(school -> toSchoolDto(school, addressService.toResponseOrNull(school.getAddressId())))
        .orElse(null);
  }

  private DependentSchoolDTO toSchoolDto(SchoolModel school, @Nullable AddressResponseDTO address) {
    return new DependentSchoolDTO(school.getToken(), school.getName(), address);
  }

  private void assertDocumentAvailable(@Nullable String document, @Nullable String excludeToken) {
    if (!StringUtils.hasText(document)) {
      return;
    }
    boolean duplicate =
        excludeToken == null
            ? dependents.existsByDocument(document)
            : dependents.existsByDocumentAndTokenNot(document, excludeToken);
    if (duplicate) {
      throw ApiProblemException.conflict("dependent.document.duplicate");
    }
  }

  private Long resolveClientIdForCreate(Jwt jwt, DependentCreateDTO dto) {
    if (isAdmin(jwt)) {
      if (!StringUtils.hasText(dto.getClientToken())) {
        throw ApiProblemException.badRequest("dependent.client_token.required");
      }
      return clients
          .findByToken(dto.getClientToken())
          .map(client -> client.getId())
          .orElseThrow(() -> ApiProblemException.notFound("client.not_found"));
    }
    return resolveClientIdForClient(jwt);
  }

  private Long resolveClientIdForClient(Jwt jwt) {
    UserModel user = requireUser(jwt);
    return clients
        .findByUserId(user.getId())
        .map(client -> client.getId())
        .orElseThrow(() -> ApiProblemException.forbidden("client.profile.not_found"));
  }

  private UserModel requireUser(Jwt jwt) {
    return users
        .findByEmail(jwt.getSubject())
        .orElseThrow(() -> ApiProblemException.notFound("user.account.not_found"));
  }

  private void assertOwnership(Jwt jwt, Long clientId) {
    if (isAdmin(jwt)) {
      return;
    }
    Long actorClientId = resolveClientIdForClient(jwt);
    if (!actorClientId.equals(clientId)) {
      throw ApiProblemException.forbidden("dependent.forbidden");
    }
  }

  private boolean isAdmin(Jwt jwt) {
    Object roles = jwt.getClaim("roles");
    if (roles instanceof Collection<?> values) {
      return values.stream().anyMatch(role -> "ROLE_ADMIN".equals(role.toString()));
    }
    return false;
  }
}
