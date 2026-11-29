package br.com.vanep.driver.service;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.dto.DriverAvailabilityRequestDTO;
import br.com.vanep.driver.dto.DriverMeSummaryResponseDTO;
import br.com.vanep.driver.dto.DriverResponseDTO;
import br.com.vanep.driver.dto.DriverUpdateRequestDTO;
import br.com.vanep.driver.mapper.DriverMapper;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DriverService {
  private final DriverRepository driverRepository;
  private final DriverMapper mapper;
  private final UserService userService;
  private final DriverRatingRepository ratings;
  private final MessageSource messages;

  public DriverService(
      DriverRepository driverRepository,
      DriverMapper mapper,
      UserService userService,
      DriverRatingRepository ratings,
      MessageSource messages) {
    this.driverRepository = driverRepository;
    this.mapper = mapper;
    this.userService = userService;
    this.ratings = ratings;
    this.messages = messages;
  }

  private String message(String key) {
    return messages.getMessage(key, null, LocaleContextHolder.getLocale());
  }

  @Transactional(readOnly = true)
  public Page<DriverResponseDTO> findAll(Pageable pageable) {
    return driverRepository.findAll(pageable).map(mapper::toResponse);
  }

  @Transactional(readOnly = true)
  public DriverResponseDTO findByToken(String token) {
    return mapper.toResponse(requireByToken(token));
  }

  @Transactional(readOnly = true)
  public DriverMeSummaryResponseDTO getMyProfile(String uid) {
    UserModel user = userService.requireByTokenAndType(uid, UserType.DRIVER);
    DriverModel driver = requireByUserId(user.getId());
    return toMeSummary(driver, user);
  }

  @Transactional
  public DriverMeSummaryResponseDTO updateMyAvailability(
      String uid, DriverAvailabilityRequestDTO request) {
    UserModel user = userService.requireByTokenAndType(uid, UserType.DRIVER);
    DriverModel driver = requireByUserId(user.getId());
    applyAvailability(driver, request.available());
    return toMeSummary(driverRepository.save(driver), user);
  }

  DriverMeSummaryResponseDTO toMeSummary(DriverModel driver, UserModel user) {
    return mapper.toMeSummary(
        driver, ratings.countByDriverId(driver.getId()), userService.toMeResponse(user));
  }

  public DriverModel requireCallerDriver(String uid) {
    return requireByUserId(userService.requireByTokenAndType(uid, UserType.DRIVER).getId());
  }

  @Transactional
  public DriverResponseDTO update(String token, DriverUpdateRequestDTO request) {
    DriverModel driver = requireByToken(token);
    applyUpdate(driver, request);
    return mapper.toResponse(driverRepository.save(driver));
  }

  @Transactional
  public void delete(String token) {
    driverRepository.delete(requireByToken(token));
  }

  @Transactional
  public DriverResponseDTO restore(String token) {
    if (driverRepository.existsDeletedByToken(token)) {
      driverRepository.restoreByToken(token);
      DriverModel restored = requireByToken(token);
      return mapper.toResponse(restored);
    }

    if (driverRepository.findByToken(token).isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, message("driver.already_active"));
    }

    throw new ResponseStatusException(HttpStatus.NOT_FOUND, message("driver.not_found"));
  }

  private void applyUpdate(DriverModel driver, DriverUpdateRequestDTO request) {
    driver.setBio(request.bio());
    driver.setCnpj(request.cnpj());
    driver.setExperienceYears(request.experienceYears());
    driver.setBasePrice(request.basePrice());
    driver.setWorkStartTime(request.workStartTime());
    driver.setWorkEndTime(request.workEndTime());
    driver.setWorkDays(request.workDays());
    driver.setWaitToleranceMinutes(request.waitToleranceMinutes());
    applyAvailability(driver, request.available());
  }

  private void applyAvailability(DriverModel driver, boolean available) {
    if (available && driver.getApprovalStatus() != DriverApprovalStatus.APPROVED) {
      throw ApiProblemException.unprocessable("driver.availability.requires_approval");
    }
    driver.setAvailable(available);
  }

  private DriverModel requireByUserId(Long userId) {
    return driverRepository
        .findByUserId(userId)
        .orElseThrow(
            () ->
                new ResponseStatusException(
                    HttpStatus.NOT_FOUND, message("user.driver_profile.not_found")));
  }

  private DriverModel requireByToken(String token) {
    return driverRepository
        .findByToken(token)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, message("driver.not_found")));
  }
}
