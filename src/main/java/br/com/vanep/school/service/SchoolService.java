package br.com.vanep.school.service;

import br.com.vanep.address.dto.AddressRequestDTO;
import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.service.AddressService;
import br.com.vanep.school.dto.SchoolRequestDTO;
import br.com.vanep.school.dto.SchoolResponseDTO;
import br.com.vanep.school.dto.SchoolUpdateRequestDTO;
import br.com.vanep.school.mapper.SchoolMapper;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SchoolService {
  private final SchoolRepository schoolRepository;
  private final SchoolMapper mapper;
  private final AddressService addressService;

  public SchoolService(
      SchoolRepository schoolRepository, SchoolMapper mapper, AddressService addressService) {
    this.schoolRepository = schoolRepository;
    this.mapper = mapper;
    this.addressService = addressService;
  }

  public Page<SchoolResponseDTO> findAll(Pageable pageable) {
    Page<SchoolModel> page = schoolRepository.findAll(pageable);
    var addressesById =
        addressService.toResponsesByIds(
            page.getContent().stream()
                .map(school -> school.getAddressId())
                .filter(Objects::nonNull)
                .distinct()
                .toList());
    return page.map(
        school ->
            mapper.toResponse(
                school,
                school.getAddressId() == null ? null : addressesById.get(school.getAddressId())));
  }

  public SchoolResponseDTO findByToken(String token) {
    return toResponse(requireByToken(token));
  }

  public Map<Long, AddressResponseDTO> findAddressesBySchoolIds(
      @Nullable Collection<Long> schoolIds) {
    if (schoolIds == null || schoolIds.isEmpty()) {
      return Map.of();
    }
    List<Long> distinctIds = schoolIds.stream().filter(Objects::nonNull).distinct().toList();
    if (distinctIds.isEmpty()) {
      return Map.of();
    }
    List<SchoolRepository.IdAndAddressId> rows = schoolRepository.findAddressIdsByIdIn(distinctIds);
    List<Long> addressIds =
        rows.stream().map(row -> row.getAddressId()).filter(Objects::nonNull).distinct().toList();
    if (addressIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, AddressResponseDTO> addressesById = addressService.toResponsesByIds(addressIds);
    Map<Long, AddressResponseDTO> addressesBySchool = new HashMap<>();
    for (SchoolRepository.IdAndAddressId row : rows) {
      Long addressId = row.getAddressId();
      if (addressId == null) {
        continue;
      }
      AddressResponseDTO address = addressesById.get(addressId);
      if (address != null) {
        addressesBySchool.put(row.getId(), address);
      }
    }
    return addressesBySchool;
  }

  @Transactional
  public SchoolResponseDTO create(SchoolRequestDTO request) {
    SchoolModel school = new SchoolModel();
    applyRequest(school, request);
    SchoolModel saved = schoolRepository.save(school);
    if (request.address() != null) {
      addressService.upsertForSchool(saved.getId(), request.address());
      saved = requireById(saved.getId());
    }
    return toResponse(saved);
  }

  @Transactional
  public SchoolResponseDTO update(String token, SchoolUpdateRequestDTO request) {
    SchoolModel school = requireByToken(token);
    applyScalarMerge(request, school);
    SchoolModel saved = schoolRepository.save(school);
    if (request.address().isPresent()) {
      applyAddressMerge(saved.getId(), request.address().get());
      saved = requireById(saved.getId());
    }
    return toResponse(saved);
  }

  @Transactional
  public void delete(String token) {
    SchoolModel school = requireByToken(token);
    addressService.clearForSchool(school.getId());
    schoolRepository.delete(school);
  }

  @Transactional
  public SchoolResponseDTO restore(String token) {
    if (schoolRepository.existsDeletedByToken(token)) {
      schoolRepository.restoreByToken(token);
      return toResponse(requireByToken(token));
    }

    if (schoolRepository.findByToken(token).isPresent()) {
      throw ApiProblemException.conflict("school.already_active");
    }

    throw ApiProblemException.notFound("school.not_found");
  }

  private void applyRequest(SchoolModel school, SchoolRequestDTO request) {
    school.setName(request.name());
  }

  private void applyScalarMerge(SchoolUpdateRequestDTO request, SchoolModel school) {
    applyName(request.name(), school);
  }

  private void applyAddressMerge(Long schoolId, AddressRequestDTO address) {
    if (address == null) {
      addressService.clearForSchool(schoolId);
      return;
    }
    addressService.upsertForSchool(schoolId, address);
  }

  private void applyName(JsonNullable<String> nameField, SchoolModel school) {
    if (!nameField.isPresent()) {
      return;
    }
    String name = nameField.get();
    if (name == null || name.isBlank()) {
      throw ApiProblemException.badRequest("school.name.blank");
    }
    school.setName(name);
  }

  private SchoolResponseDTO toResponse(SchoolModel school) {
    return mapper.toResponse(school, addressService.toResponseOrNull(school.getAddressId()));
  }

  private SchoolModel requireByToken(String token) {
    return schoolRepository
        .findByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("school.not_found"));
  }

  private SchoolModel requireById(Long id) {
    return schoolRepository
        .findById(id)
        .orElseThrow(() -> ApiProblemException.notFound("school.not_found"));
  }
}
