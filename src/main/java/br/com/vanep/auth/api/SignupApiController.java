package br.com.vanep.auth.api;

import br.com.vanep.auth.dto.AssistantSignupRequestDTO;
import br.com.vanep.auth.dto.ClientSignupRequestDTO;
import br.com.vanep.auth.dto.DriverSignupRequestDTO;
import br.com.vanep.auth.dto.GoogleSignupCompleteRequestDTO;
import br.com.vanep.auth.dto.SignupDuplicateCheckRequestDTO;
import br.com.vanep.auth.dto.SignupEmailCodeRequestDTO;
import br.com.vanep.auth.dto.SignupEmailCodeResponseDTO;
import br.com.vanep.auth.dto.SignupResponseDTO;
import br.com.vanep.auth.signup.GoogleSignupService;
import br.com.vanep.auth.signup.PasswordSignupService;
import br.com.vanep.auth.signup.SignupEmailCodeService;
import br.com.vanep.auth.web.RegistrationService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/signup")
public class SignupApiController {

  private final RegistrationService registrationService;
  private final PasswordSignupService passwordSignupService;
  private final GoogleSignupService googleSignupService;
  private final SignupEmailCodeService signupEmailCodes;

  public SignupApiController(
      RegistrationService registrationService,
      PasswordSignupService passwordSignupService,
      GoogleSignupService googleSignupService,
      SignupEmailCodeService signupEmailCodes) {
    this.registrationService = registrationService;
    this.passwordSignupService = passwordSignupService;
    this.googleSignupService = googleSignupService;
    this.signupEmailCodes = signupEmailCodes;
  }

  @PostMapping("/client")
  @ResponseStatus(HttpStatus.CREATED)
  public SignupResponseDTO registerClient(@Valid @RequestBody ClientSignupRequestDTO request) {
    return toResponse(passwordSignupService.register(UserType.CLIENT, request));
  }

  @PostMapping("/driver")
  @ResponseStatus(HttpStatus.CREATED)
  public SignupResponseDTO registerDriver(@Valid @RequestBody DriverSignupRequestDTO request) {
    return toResponse(passwordSignupService.register(UserType.DRIVER, request));
  }

  @PostMapping("/assistant")
  @ResponseStatus(HttpStatus.CREATED)
  public SignupResponseDTO registerAssistant(
      @Valid @RequestBody AssistantSignupRequestDTO request) {
    return toResponse(passwordSignupService.register(UserType.ASSISTANT, request));
  }

  /**
   * Answers {@code 204} when none of the given fields is taken, or {@code 409} listing every taken
   * one, so the app can warn before the last step. Sign-up itself checks again.
   */
  @PostMapping("/check")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void checkDuplicates(@RequestBody SignupDuplicateCheckRequestDTO request) {
    registrationService.rejectDuplicates(request.email(), request.document(), request.phone());
  }

  /**
   * Sends the code that password sign-up asks for. Creates no account, and unlike the other code
   * routes it says when it refuses: {@code /check} already tells whether the e-mail is taken.
   */
  @PostMapping("/email-code")
  public SignupEmailCodeResponseDTO sendEmailCode(
      @Valid @RequestBody SignupEmailCodeRequestDTO request, HttpServletRequest httpRequest) {
    return signupEmailCodes.send(request, httpRequest.getRemoteAddr());
  }

  @PostMapping("/complete")
  @ResponseStatus(HttpStatus.CREATED)
  public SignupResponseDTO completeGoogleSignup(
      @Valid @RequestBody GoogleSignupCompleteRequestDTO request) {
    return toResponse(googleSignupService.completeRegistration(request));
  }

  private static SignupResponseDTO toResponse(UserModel user) {
    return new SignupResponseDTO(user.getEmail(), user.isVerified());
  }
}
