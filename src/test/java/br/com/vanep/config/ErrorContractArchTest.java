package br.com.vanep.config;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.springframework.web.bind.annotation.ControllerAdvice;

@AnalyzeClasses(packages = "br.com.vanep", importOptions = ImportOption.DoNotIncludeTests.class)
class ErrorContractArchTest {

  @ArchTest
  static final ArchRule no_classes_outside_advice_depend_on_response_status_exception =
      noClasses()
          .that()
          .doNotHaveFullyQualifiedName(ApiErrorAdvice.class.getName())
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName("org.springframework.web.server.ResponseStatusException");

  @ArchTest
  static void single_controller_advice_must_be_api_error_advice(JavaClasses importedClasses) {
    List<JavaClass> advices =
        importedClasses.stream()
            .filter(javaClass -> javaClass.isMetaAnnotatedWith(ControllerAdvice.class))
            .toList();
    assertThat(advices)
        .extracting(JavaClass::getName)
        .containsExactly(ApiErrorAdvice.class.getName());
  }
}
