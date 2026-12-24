package br.com.vanep.config;

import java.util.List;
import java.util.Set;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.util.TokenBuffer;

final class StrictPropertiesDeserializer extends ValueDeserializer<Object> {

  private final Class<?> targetClass;
  private final Set<String> forbiddenProperties;
  private final Set<String> knownProperties;
  private final ValueDeserializer<Object> delegate;

  @SuppressWarnings("unchecked")
  StrictPropertiesDeserializer(
      Class<?> targetClass,
      Set<String> forbiddenProperties,
      Set<String> knownProperties,
      ValueDeserializer<?> delegate) {
    this.targetClass = targetClass;
    this.forbiddenProperties = forbiddenProperties;
    this.knownProperties = knownProperties;
    this.delegate = (ValueDeserializer<Object>) delegate;
  }

  @Override
  public void resolve(DeserializationContext context) {
    delegate.resolve(context);
  }

  @Override
  public Object deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.isExpectedStartObjectToken()) {
      return delegate.deserialize(parser, context);
    }

    TokenBuffer buffer = context.bufferAsCopyOfValue(parser);
    try (JsonParser checkParser = buffer.asParserOnFirstToken(context, parser)) {
      while (checkParser.nextToken() == JsonToken.PROPERTY_NAME) {
        String fieldName = checkParser.currentName();
        if (fieldName != null && forbiddenProperties.contains(fieldName)) {
          throw UnrecognizedPropertyException.from(
              checkParser, targetClass, fieldName, List.copyOf(knownProperties));
        }
        checkParser.nextToken();
        checkParser.skipChildren();
      }
    }

    try (JsonParser delegateParser = buffer.asParserOnFirstToken(context, parser)) {
      return delegate.deserialize(delegateParser, context);
    }
  }

  @Override
  public ValueDeserializer<?> createContextual(
      DeserializationContext context, BeanProperty property) {
    ValueDeserializer<?> contextualDelegate = delegate.createContextual(context, property);
    if (contextualDelegate == delegate) {
      return this;
    }
    return new StrictPropertiesDeserializer(
        targetClass, forbiddenProperties, knownProperties, contextualDelegate);
  }

  @Override
  public ValueDeserializer<?> getDelegatee() {
    return delegate;
  }

  @Override
  public Class<?> handledType() {
    return targetClass;
  }

  @Override
  public boolean isCachable() {
    return delegate.isCachable();
  }
}
