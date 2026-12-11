package br.com.vanep.user.service;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.validation.CpfValidator;
import br.com.vanep.user.dto.UserDetailResponseDTO;
import br.com.vanep.user.dto.UserLinkResponseDTO;
import br.com.vanep.user.dto.UserSearchRequestDTO;
import br.com.vanep.user.dto.UserSummaryResponseDTO;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.mapper.UserLookupMapper;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserLookupService {
  private static final int CPF_LENGTH = 11;

  private final UserRepository users;
  private final ClientDriverRepository clientDrivers;
  private final DriverRepository drivers;
  private final AssistantRepository assistants;
  private final UserLookupMapper mapper;

  public UserLookupService(
      UserRepository users,
      ClientDriverRepository clientDrivers,
      DriverRepository drivers,
      AssistantRepository assistants,
      UserLookupMapper mapper) {
    this.users = users;
    this.clientDrivers = clientDrivers;
    this.drivers = drivers;
    this.assistants = assistants;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true)
  public PagedModel<UserSummaryResponseDTO> search(UserSearchRequestDTO request) {
    String term = normalizeTerm(request.q());
    PageRequest page =
        PageRequest.of(
            request.page(),
            request.size(),
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    return new PagedModel<>(
        users
            .search(request.type(), likePattern(term), cpfDigits(term), page)
            .map(mapper::toSummary));
  }

  @Transactional(readOnly = true)
  public UserDetailResponseDTO findByToken(String token) {
    UserModel user =
        users
            .findByToken(token)
            .filter(found -> found.getType() != UserType.ADMIN)
            .orElseThrow(() -> ApiProblemException.notFound("user.account.not_found"));
    return mapper.toDetail(user, findLinks(user));
  }

  List<UserLinkResponseDTO> findLinks(UserModel user) {
    return switch (user.getType()) {
      case CLIENT -> findClientLinks(user);
      case DRIVER -> findDriverLinks(user);
      case ASSISTANT -> findAssistantLinks(user);
      case ADMIN -> List.of();
    };
  }

  private List<UserLinkResponseDTO> findClientLinks(UserModel client) {
    return clientDrivers.findByClientUserId(client.getId()).stream()
        .map(link -> mapper.toLink(link.getDriver().getUser(), link.getStatus()))
        .toList();
  }

  private List<UserLinkResponseDTO> findDriverLinks(UserModel driverUser) {
    Stream<UserLinkResponseDTO> clients =
        clientDrivers.findByDriverUserId(driverUser.getId()).stream().map(this::toClientLink);
    Stream<UserLinkResponseDTO> helpers =
        drivers
            .findByUserId(driverUser.getId())
            .map(driver -> assistants.findByDriverId(driver.getId()).stream())
            .orElseGet(Stream::empty)
            .map(this::toAssistantLink);
    return Stream.concat(clients, helpers).toList();
  }

  private List<UserLinkResponseDTO> findAssistantLinks(UserModel assistantUser) {
    return assistants
        .findByUserId(assistantUser.getId())
        .map(AssistantModel::getDriver)
        .map(driver -> mapper.toLink(driver.getUser(), RelationshipStatus.ACTIVE))
        .stream()
        .toList();
  }

  private UserLinkResponseDTO toClientLink(ClientDriverModel link) {
    return mapper.toLink(link.getClient().getUser(), link.getStatus());
  }

  private UserLinkResponseDTO toAssistantLink(AssistantModel assistant) {
    return mapper.toLink(assistant.getUser(), mapper.toRelationshipStatus(assistant.getStatus()));
  }

  static @Nullable String normalizeTerm(@Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.strip().toLowerCase(Locale.ROOT);
  }

  static @Nullable String likePattern(@Nullable String term) {
    return term == null ? null : "%" + term.replaceAll("([\\\\%_])", "\\\\$1") + "%";
  }

  static @Nullable String cpfDigits(@Nullable String term) {
    if (term == null) {
      return null;
    }
    String digits = CpfValidator.normalize(term);
    return digits.length() == CPF_LENGTH ? digits : null;
  }
}
