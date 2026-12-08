package br.com.vanep.dependentguardian.service;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependentguardian.dto.DependentGuardianPermissionsDTO;
import br.com.vanep.dependentguardian.dto.DependentGuardianResponseDTO;
import br.com.vanep.dependentguardian.dto.GuardianInvitePreviewDTO;
import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
import br.com.vanep.dependentguardian.event.DependentGuardianEvent;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository.GuardianContactRow;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository.SharedDependentRow;
import br.com.vanep.driverstudent.dto.StudentGuardianDTO;
import br.com.vanep.familyinvite.service.FamilyInviteCodeGenerator;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DependentGuardianService {

  static final Duration INVITE_TTL = Duration.ofHours(72);

  private final DependentGuardianRepository guardians;
  private final DependentRepository dependents;
  private final ClientRepository clients;
  private final UserRepository users;
  private final FamilyInviteCodeGenerator codeGenerator;
  private final ApplicationEventPublisher events;

  public DependentGuardianService(
      DependentGuardianRepository guardians,
      DependentRepository dependents,
      ClientRepository clients,
      UserRepository users,
      FamilyInviteCodeGenerator codeGenerator,
      ApplicationEventPublisher events) {
    this.guardians = guardians;
    this.dependents = dependents;
    this.clients = clients;
    this.users = users;
    this.codeGenerator = codeGenerator;
    this.events = events;
  }

  @Transactional(readOnly = true)
  public Optional<DependentGuardianModel> findActive(Long dependentId, Long clientId) {
    return guardians.findActive(dependentId, clientId);
  }

  @Transactional(readOnly = true)
  public List<SharedDependentRow> findSharedWith(Long clientId) {
    return guardians.findActiveSharedWith(clientId);
  }

  // The driver's contacts for each child: the owner first, then the approved secondary.
  @Transactional(readOnly = true)
  public Map<String, List<StudentGuardianDTO>> findContactsOf(Collection<String> dependentTokens) {
    if (dependentTokens.isEmpty()) {
      return Map.of();
    }
    return Stream.concat(
            guardians.findOwnerContacts(dependentTokens).stream()
                .map(row -> Map.entry(row.getDependentToken(), contactOf(row, true))),
            guardians.findSecondaryContacts(dependentTokens).stream()
                .map(row -> Map.entry(row.getDependentToken(), contactOf(row, false))))
        .collect(
            Collectors.groupingBy(
                entry -> entry.getKey(),
                Collectors.mapping(entry -> entry.getValue(), Collectors.toList())));
  }

  private static StudentGuardianDTO contactOf(GuardianContactRow row, boolean primary) {
    return new StudentGuardianDTO(row.getName(), row.getPhone(), primary);
  }

  // Owner side. Every write locks the dependent row, so owner requests, the secondary's accept of
  // a new code and the dependent's delete never interleave on the same guardian row.

  @Transactional
  public DependentGuardianResponseDTO invite(
      Jwt jwt, String dependentToken, DependentGuardianPermissionsDTO permissions) {
    DependentModel dependent = lockOwnDependent(jwt, dependentToken);
    guardians
        .findByDependentId(dependent.getId())
        .ifPresent(
            existing -> {
              // Only an unused invite that already expired gives way to a new one.
              if (existing.getStatus() != DependentGuardianStatus.INVITED || !isExpired(existing)) {
                throw ApiProblemException.conflict("dependent_guardian.already_exists");
              }
              guardians.delete(existing);
              // Soft deletes run after inserts on flush; flushing frees the partial unique index.
              guardians.flush();
            });
    DependentGuardianModel guardian = new DependentGuardianModel();
    guardian.setDependentId(dependent.getId());
    guardian.setCode(generateUniqueCode());
    guardian.setExpiresAt(Instant.now().plus(INVITE_TTL));
    applyPermissions(guardian, permissions);
    return toResponse(guardians.saveAndFlush(guardian));
  }

  @Transactional(readOnly = true)
  public DependentGuardianResponseDTO findOfDependent(Jwt jwt, String dependentToken) {
    DependentModel dependent = requireDependent(dependentToken);
    assertOwner(callerClient(jwt), dependent);
    return toResponse(requireGuardianOf(dependent));
  }

  @Transactional
  public void remove(Jwt jwt, String dependentToken) {
    DependentModel dependent = lockOwnDependent(jwt, dependentToken);
    DependentGuardianModel guardian = requireGuardianOf(dependent);
    guardians.delete(guardian);
    notifyGuardian(NotificationType.GUARDIAN_REMOVED, guardian, dependent);
  }

  @Transactional
  public DependentGuardianResponseDTO updatePermissions(
      Jwt jwt, String dependentToken, DependentGuardianPermissionsDTO permissions) {
    DependentModel dependent = lockOwnDependent(jwt, dependentToken);
    DependentGuardianModel guardian = requireGuardianOf(dependent);
    applyPermissions(guardian, permissions);
    DependentGuardianModel saved = guardians.save(guardian);
    if (saved.isActive()) {
      notifyGuardian(NotificationType.GUARDIAN_PERMISSIONS_CHANGED, saved, dependent);
    }
    return toResponse(saved);
  }

  @Transactional
  public DependentGuardianResponseDTO approve(Jwt jwt, String dependentToken) {
    DependentModel dependent = lockOwnDependent(jwt, dependentToken);
    DependentGuardianModel guardian = requireGuardianOf(dependent);
    if (guardian.getStatus() != DependentGuardianStatus.AWAITING_APPROVAL) {
      throw ApiProblemException.conflict("dependent_guardian.not_awaiting_approval");
    }
    guardian.setStatus(DependentGuardianStatus.ACTIVE);
    guardian.setApprovedAt(Instant.now());
    DependentGuardianModel saved = guardians.save(guardian);
    notifyGuardian(NotificationType.GUARDIAN_APPROVED, saved, dependent);
    return toResponse(saved);
  }

  /** Called by the dependent's delete, inside its lock: the guardian goes with the dependent. */
  @Transactional
  public void removeOfDeletedDependent(DependentModel dependent) {
    guardians
        .findByDependentId(dependent.getId())
        .ifPresent(
            guardian -> {
              guardians.delete(guardian);
              notifyGuardian(NotificationType.GUARDIAN_REMOVED, guardian, dependent);
            });
  }

  // Secondary side.

  @Transactional(readOnly = true)
  public GuardianInvitePreviewDTO preview(Jwt jwt, String code) {
    ClientModel caller = callerClient(jwt);
    DependentGuardianModel guardian =
        guardians
            .findByCode(code)
            .orElseThrow(() -> ApiProblemException.notFound("dependent_guardian.invite.not_found"));
    DependentModel dependent = requireUsableInvite(guardian, caller);
    return new GuardianInvitePreviewDTO(
        dependent.getName(),
        firstNameOf(ownerOf(dependent).getUser().getName()),
        guardian.getExpiresAt(),
        hasPossibleDuplicate(caller, dependent));
  }

  @Transactional
  public void accept(Jwt jwt, String code) {
    ClientModel caller = callerClient(jwt);
    // The row lock makes the code single use: a concurrent accept waits, then finds it used.
    DependentGuardianModel guardian =
        guardians
            .lockByCode(code)
            .orElseThrow(() -> ApiProblemException.notFound("dependent_guardian.invite.not_found"));
    DependentModel dependent = requireUsableInvite(guardian, caller);
    guardian.setClientId(caller.getId());
    guardian.setStatus(DependentGuardianStatus.AWAITING_APPROVAL);
    guardian.setAcceptedAt(Instant.now());
    guardians.save(guardian);
    publish(NotificationType.GUARDIAN_INVITE_ACCEPTED, ownerOf(dependent), caller, dependent);
  }

  @Transactional
  public void leave(Jwt jwt, String dependentToken) {
    ClientModel caller = callerClient(jwt);
    DependentModel dependent = requireDependent(dependentToken);
    DependentGuardianModel guardian =
        guardians
            .findByDependentId(dependent.getId())
            .filter(found -> caller.getId().equals(found.getClientId()))
            .orElseThrow(() -> ApiProblemException.notFound("dependent_guardian.not_found"));
    guardians.delete(guardian);
    publish(NotificationType.GUARDIAN_LEFT, ownerOf(dependent), caller, dependent);
  }

  private DependentModel requireUsableInvite(DependentGuardianModel guardian, ClientModel caller) {
    if (guardian.getStatus() != DependentGuardianStatus.INVITED) {
      throw ApiProblemException.conflict("dependent_guardian.invite.used");
    }
    if (isExpired(guardian)) {
      throw ApiProblemException.unprocessable("dependent_guardian.invite.expired");
    }
    DependentModel dependent =
        dependents
            .findById(guardian.getDependentId())
            .orElseThrow(() -> ApiProblemException.notFound("dependent_guardian.invite.not_found"));
    if (dependent.getClientId().equals(caller.getId())) {
      throw ApiProblemException.unprocessable("dependent_guardian.invite.own_dependent");
    }
    return dependent;
  }

  // Warn only: each parent may have registered the same child, and nothing is merged. The CPF is
  // already unique across active dependents, so only name and birth date can repeat.
  boolean hasPossibleDuplicate(ClientModel caller, DependentModel shared) {
    return shared.getBirthDate() != null
        && dependents.findByClientId(caller.getId()).stream()
            .anyMatch(
                own ->
                    shared.getBirthDate().equals(own.getBirthDate())
                        && shared.getName().strip().equalsIgnoreCase(own.getName().strip()));
  }

  private void notifyGuardian(
      NotificationType type, DependentGuardianModel guardian, DependentModel dependent) {
    if (guardian.getClientId() == null) {
      return; // nobody accepted the invite yet
    }
    clients
        .findById(guardian.getClientId())
        .ifPresent(recipient -> publish(type, recipient, ownerOf(dependent), dependent));
  }

  private void publish(
      NotificationType type, ClientModel recipient, ClientModel actor, DependentModel dependent) {
    events.publishEvent(
        new DependentGuardianEvent(
            type,
            recipient.getUser().getId(),
            dependent.getToken(),
            dependent.getName(),
            firstNameOf(actor.getUser().getName())));
  }

  private static void applyPermissions(
      DependentGuardianModel guardian, DependentGuardianPermissionsDTO permissions) {
    guardian.setCanEditSchoolDays(permissions.canEditSchoolDays());
    guardian.setCanEditDetails(permissions.canEditDetails());
    guardian.setCanViewContract(permissions.canViewContract());
  }

  private DependentGuardianResponseDTO toResponse(DependentGuardianModel guardian) {
    String guardianName =
        guardian.getClientId() == null
            ? null
            : clients
                .findById(guardian.getClientId())
                .map(client -> client.getUser().getName())
                .orElse(null);
    return DependentGuardianResponseDTO.of(guardian, guardianName);
  }

  private String generateUniqueCode() {
    String code = codeGenerator.generateCode();
    while (guardians.findByCode(code).isPresent()) {
      code = codeGenerator.generateCode();
    }
    return code;
  }

  private static boolean isExpired(DependentGuardianModel guardian) {
    return guardian.getExpiresAt().isBefore(Instant.now());
  }

  static String firstNameOf(String name) {
    return name.strip().split("\\s+")[0];
  }

  private DependentModel lockOwnDependent(Jwt jwt, String dependentToken) {
    ClientModel caller = callerClient(jwt);
    DependentModel dependent =
        dependents
            .lockByToken(dependentToken)
            .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
    assertOwner(caller, dependent);
    return dependent;
  }

  private DependentModel requireDependent(String dependentToken) {
    return dependents
        .findByToken(dependentToken)
        .orElseThrow(() -> ApiProblemException.notFound("dependent.not_found"));
  }

  private static void assertOwner(ClientModel caller, DependentModel dependent) {
    if (!Objects.equals(caller.getId(), dependent.getClientId())) {
      throw ApiProblemException.forbidden("dependent.forbidden");
    }
  }

  private DependentGuardianModel requireGuardianOf(DependentModel dependent) {
    return guardians
        .findByDependentId(dependent.getId())
        .orElseThrow(() -> ApiProblemException.notFound("dependent_guardian.not_found"));
  }

  private ClientModel ownerOf(DependentModel dependent) {
    return clients
        .findById(dependent.getClientId())
        .orElseThrow(() -> ApiProblemException.notFound("client.not_found"));
  }

  private ClientModel callerClient(Jwt jwt) {
    return users
        .findByEmail(jwt.getSubject())
        .flatMap(user -> clients.findByUserId(user.getId()))
        .orElseThrow(() -> ApiProblemException.forbidden("client.profile.not_found"));
  }
}
