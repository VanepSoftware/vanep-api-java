package br.com.vanep.config;

import br.com.vanep.shared.validation.RejectJsonProperties;
import java.io.Serial;
import java.util.Set;
import java.util.stream.Collectors;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.ValueDeserializerModifier;
import tools.jackson.databind.introspect.BeanPropertyDefinition;

final class StrictPropertiesDeserializerModifier extends ValueDeserializerModifier {

  @Serial private static final long serialVersionUID = 1L;

  @Override
  public ValueDeserializer<?> modifyDeserializer(
      DeserializationConfig config,
      BeanDescription.Supplier beanDescRef,
      ValueDeserializer<?> deserializer) {
    Class<?> beanClass = beanDescRef.getBeanClass();
    RejectJsonProperties rejected = beanClass.getAnnotation(RejectJsonProperties.class);
    if (rejected == null) {
      return deserializer;
    }
    Set<String> forbiddenProperties = Set.of(rejected.value());
    Set<String> knownProperties =
        beanDescRef.get().findProperties().stream()
            .map(BeanPropertyDefinition::getName)
            .collect(Collectors.toUnmodifiableSet());
    return new StrictPropertiesDeserializer(
        beanClass, forbiddenProperties, knownProperties, deserializer);
  }
}
