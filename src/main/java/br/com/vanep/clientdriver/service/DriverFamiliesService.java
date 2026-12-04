package br.com.vanep.clientdriver.service;

import br.com.vanep.clientdriver.dto.DriverFamiliesResponseDTO;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DriverFamiliesService {
  private final DriverService drivers;
  private final ClientDriverRepository links;

  public DriverFamiliesService(DriverService drivers, ClientDriverRepository links) {
    this.drivers = drivers;
    this.links = links;
  }

  @Transactional(readOnly = true)
  public DriverFamiliesResponseDTO findMyFamilies(String callerUid) {
    DriverModel driver = drivers.requireCallerDriver(callerUid);
    return new DriverFamiliesResponseDTO(links.countActiveFamilies(driver.getId()));
  }
}
