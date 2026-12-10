package br.com.vanep.dependentguardian.service;

import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository.SharedDependentRow;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DependentGuardianService {

  private final DependentGuardianRepository guardians;

  public DependentGuardianService(DependentGuardianRepository guardians) {
    this.guardians = guardians;
  }

  @Transactional(readOnly = true)
  public Optional<DependentGuardianModel> findActive(Long dependentId, Long clientId) {
    return guardians.findActive(dependentId, clientId);
  }

  @Transactional(readOnly = true)
  public List<SharedDependentRow> findSharedWith(Long clientId) {
    return guardians.findActiveSharedWith(clientId);
  }
}
