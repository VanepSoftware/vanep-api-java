package br.com.vanep.auth.signup;

import br.com.vanep.auth.dto.AccountSignupRequestDTO;
import br.com.vanep.auth.exception.InvalidSignupCodeException;
import br.com.vanep.auth.web.RegistrationService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordSignupService {

  private final SignupEmailCodeService signupEmailCodes;
  private final RegistrationService registrationService;

  public PasswordSignupService(
      SignupEmailCodeService signupEmailCodes, RegistrationService registrationService) {
    this.signupEmailCodes = signupEmailCodes;
    this.registrationService = registrationService;
  }

  /**
   * One transaction, so a duplicate found while creating the account gives the code back unused. A
   * wrong code is the exception: nothing but its attempt was written, and that must be kept.
   */
  @Transactional(noRollbackFor = InvalidSignupCodeException.class)
  public UserModel register(UserType type, AccountSignupRequestDTO request) {
    // Before the code: whoever retries after losing the answer learns that the account exists.
    registrationService.rejectDuplicates(
        request.getEmail(), request.getDocument(), request.getPhone());
    if (!signupEmailCodes.consume(request.getEmail(), request.getCode())) {
      throw new InvalidSignupCodeException();
    }
    return registrationService.registerWithProvenEmail(type, request);
  }
}
