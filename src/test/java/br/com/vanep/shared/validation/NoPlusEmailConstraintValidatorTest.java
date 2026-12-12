package br.com.vanep.shared.validation;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.assistant.dto.AssistantInviteCreateRequestDTO;
import br.com.vanep.auth.web.AccountSignupForm;
import br.com.vanep.client.dto.ClientUpdateRequestDTO;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullable;

class NoPlusEmailConstraintValidatorTest {

  private static ValidatorFactory validatorFactory;
  private static Validator beanValidator;

  private final NoPlusEmailConstraintValidator validator = new NoPlusEmailConstraintValidator();

  @BeforeAll
  static void setUpValidator() {
    validatorFactory = Validation.buildDefaultValidatorFactory();
    beanValidator = validatorFactory.getValidator();
  }

  @AfterAll
  static void tearDownValidator() {
    validatorFactory.close();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "maria@gmail.com", "maria.silva@vanep.com.br"})
  void acceptsBlankAndStandardEmails(String email) {
    assertThat(validator.isValid(email, null)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"maria+vanep@gmail.com", "+maria@gmail.com", "a+b+c@vanep.com"})
  void rejectsEmailsContainingPlus(String email) {
    assertThat(validator.isValid(email, null)).isFalse();
  }

  @Test
  void defaultMessageKeyMatchesBundle() throws NoSuchMethodException {
    String defaultMessage = (String) NoPlusEmail.class.getMethod("message").getDefaultValue();
    assertThat(defaultMessage).isEqualTo("{user.email.plus_not_allowed}");
  }

  @Test
  void beanValidationRejectsPlusOnWebSignupClientUpdateAndAssistantInvite() {
    AccountSignupForm webForm = new AccountSignupForm();
    webForm.setName("Maria");
    webForm.setEmail("maria+web@gmail.com");
    webForm.setPassword("Secret@1");
    webForm.setDocument("39053344705");
    webForm.setAcceptTerms(true);
    Set<ConstraintViolation<AccountSignupForm>> webViolations = beanValidator.validate(webForm);
    assertThat(webViolations)
        .extracting(ConstraintViolation::getMessageTemplate)
        .contains("{user.email.plus_not_allowed}");

    ClientUpdateRequestDTO clientUpdate =
        new ClientUpdateRequestDTO(
            JsonNullable.undefined(),
            JsonNullable.of("maria+admin@gmail.com"),
            JsonNullable.undefined(),
            JsonNullable.undefined());
    Set<ConstraintViolation<ClientUpdateRequestDTO>> clientViolations =
        beanValidator.validate(clientUpdate);
    assertThat(clientViolations)
        .extracting(ConstraintViolation::getMessageTemplate)
        .contains("{user.email.plus_not_allowed}");

    AssistantInviteCreateRequestDTO invite =
        new AssistantInviteCreateRequestDTO("assistente+1@gmail.com");
    Set<ConstraintViolation<AssistantInviteCreateRequestDTO>> inviteViolations =
        beanValidator.validate(invite);
    assertThat(inviteViolations)
        .extracting(ConstraintViolation::getMessageTemplate)
        .contains("{user.email.plus_not_allowed}");
  }
}
