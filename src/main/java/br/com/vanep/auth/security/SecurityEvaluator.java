package br.com.vanep.auth.security;

import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.vehicle.repository.VehicleRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service("sec")
public class SecurityEvaluator {

  private final ClientDriverRepository clientDriverRepository;
  private final VehicleRepository vehicleRepository;
  private final ContractRepository contractRepository;

  public SecurityEvaluator(
      ClientDriverRepository clientDriverRepository,
      VehicleRepository vehicleRepository,
      ContractRepository contractRepository) {
    this.clientDriverRepository = clientDriverRepository;
    this.vehicleRepository = vehicleRepository;
    this.contractRepository = contractRepository;
  }

  public boolean isVehicleOwner(String token, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(
            uid ->
                vehicleRepository
                    .findDriverUserTokenByVehicleToken(token)
                    .map(driverUserToken -> driverUserToken.equals(uid)))
        .orElse(false);
  }

  public boolean isClientDriverLinkParty(String token, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .map(
            uid ->
                clientDriverRepository
                        .findClientUserTokenByLinkToken(token)
                        .map(uid::equals)
                        .orElse(false)
                    || clientDriverRepository
                        .findDriverUserTokenByLinkToken(token)
                        .map(uid::equals)
                        .orElse(false))
        .orElse(false);
  }

  public boolean isContractParty(String token, Authentication authentication) {
    return contractRepository
        .findClientDriverTokenByToken(token)
        .map(linkToken -> isClientDriverLinkParty(linkToken, authentication))
        .orElse(false);
  }
}
