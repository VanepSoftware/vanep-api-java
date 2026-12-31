package br.com.vanep.auth.web;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.auth.dto.AccountSignupRequestDTO;
import br.com.vanep.auth.dto.AssistantSignupRequestDTO;
import br.com.vanep.auth.dto.ClientSignupRequestDTO;
import br.com.vanep.auth.dto.DriverSignupFields;
import br.com.vanep.auth.dto.DriverSignupRequestDTO;
import br.com.vanep.auth.exception.SignupDuplicateException;
import br.com.vanep.auth.exception.SignupDuplicateException.DuplicateField;
import br.com.vanep.auth.security.UserPasswordService;
import br.com.vanep.auth.verification.EmailVerificationService;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.validation.CpfValidator;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
  private final UserRepository users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final AssistantRepository assistants;
  private final UserPasswordService userPasswords;
  private final EmailVerificationService emailVerification;
  private final MessageSource messages;

  public RegistrationService(
      UserRepository users,
      ClientRepository clients,
      DriverRepository drivers,
      AssistantRepository assistants,
      UserPasswordService userPasswords,
      EmailVerificationService emailVerification,
      MessageSource messages) {
    this.users = users;
    this.clients = clients;
    this.drivers = drivers;
    this.assistants = assistants;
    this.userPasswords = userPasswords;
    this.emailVerification = emailVerification;
    this.messages = messages;
  }

  @Transactional
  public UserModel registerClient(ClientSignupRequestDTO request) {
    UserModel user = createUser(UserType.CLIENT, request);
    createRoleRecord(user, UserType.CLIENT, null);
    emailVerification.startVerification(user);
    return user;
  }

  @Transactional
  public UserModel registerDriver(DriverSignupRequestDTO request) {
    UserModel user = createUser(UserType.DRIVER, request);
    createRoleRecord(user, UserType.DRIVER, request);
    emailVerification.startVerification(user);
    return user;
  }

  @Transactional
  public UserModel registerAssistant(AssistantSignupRequestDTO request) {
    UserModel user = createUser(UserType.ASSISTANT, request);
    createRoleRecord(user, UserType.ASSISTANT, null);
    emailVerification.startVerification(user);
    return user;
  }

  /** For a sign-up that already proved the e-mail with a code, so no verification goes out. */
  @Transactional
  public UserModel registerWithProvenEmail(UserType type, AccountSignupRequestDTO request) {
    UserModel user = createUser(type, request);
    user.setVerified(true);
    createRoleRecord(user, type, request instanceof DriverSignupFields fields ? fields : null);
    return user;
  }

  /** Shared with the Google sign-up completion, so every channel creates the same role record. */
  public void createRoleRecord(
      UserModel user, UserType type, @Nullable DriverSignupFields driverFields) {
    switch (type) {
      case CLIENT -> {
        ClientModel client = new ClientModel();
        client.setUser(user);
        clients.save(client);
      }
      case DRIVER -> {
        DriverModel driver = new DriverModel();
        driver.setUser(user);
        driver.setDisplayName(user.getName());
        if (driverFields != null) {
          driver.setDisplayName(driverFields.getDisplayName().trim());
          driver.setCnpj(driverFields.getCnpj());
          driver.setExperienceYears(driverFields.getExperienceYears());
        }
        driver.setApprovalStatus(DriverApprovalStatus.PENDING);
        drivers.save(driver);
      }
      case ASSISTANT -> {
        AssistantModel assistant = new AssistantModel();
        assistant.setUser(user);
        assistants.save(assistant);
      }
      case ADMIN ->
          throw new IllegalArgumentException("Admin accounts are not created by sign-up.");
    }
  }

  UserModel createUser(UserType type, AccountSignupRequestDTO request) {
    String document = CpfValidator.normalize(request.getDocument());
    rejectDuplicates(request.getEmail(), document, request.getPhone());
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(request.getName());
    user.setEmail(Objects.requireNonNull(normalizeEmail(request.getEmail())));
    userPasswords.assignEncodedPassword(user, request.getPassword());
    user.setDocument(document);
    user.setPhone(normalizePhone(request.getPhone()));
    user.setBirthDate(request.getBirthDate());
    user.setGender(request.getGender());
    user.setVerified(false);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  /** Checks every field before failing, so the answer lists all duplicates instead of the first. */
  public void rejectDuplicates(
      @Nullable String email, @Nullable String document, @Nullable String phone) {
    List<DuplicateField> duplicates = new ArrayList<>();
    String normalizedEmail = normalizeEmail(email);
    if (normalizedEmail != null
        && !normalizedEmail.isBlank()
        && (users.existsByEmail(normalizedEmail)
            || users.existsByEmailIgnoreCase(normalizedEmail))) {
      duplicates.add(duplicateField("email", "auth.signup.email.duplicate"));
    }
    String normalizedDocument = document == null ? "" : CpfValidator.normalize(document);
    if (!normalizedDocument.isEmpty() && users.existsByDocument(normalizedDocument)) {
      duplicates.add(duplicateField("document", "auth.signup.document.duplicate"));
    }
    String phoneDigits = normalizePhone(phone);
    if (phoneDigits != null && !phoneDigits.isEmpty() && users.existsByPhone(phoneDigits)) {
      duplicates.add(duplicateField("phone", "auth.signup.phone.duplicate"));
    }
    if (!duplicates.isEmpty()) {
      throw new SignupDuplicateException(duplicates);
    }
  }

  private DuplicateField duplicateField(String field, String messageKey) {
    return new DuplicateField(
        field, messageKey, messages.getMessage(messageKey, null, LocaleContextHolder.getLocale()));
  }

  /** Same form used to check and to store, so a masked number still matches the stored one. */
  public static @Nullable String normalizePhone(@Nullable String raw) {
    return raw == null ? null : raw.replaceAll("\\D", "");
  }

  public static @Nullable String normalizeEmail(@Nullable String raw) {
    return raw == null ? null : raw.trim();
  }
}
