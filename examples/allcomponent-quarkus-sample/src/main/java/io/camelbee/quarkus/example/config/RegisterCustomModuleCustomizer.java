package io.camelbee.quarkus.example.config;

import com.fasterxml.jackson.annotation.JsonInclude.Include;
import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import jakarta.inject.Singleton;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Customizes the Jackson 3 mapper Quarkus builds. The java.time and parameter-names modules that
 * Jackson 2 needed registered here are part of Jackson 3 itself.
 */
@Singleton
public class RegisterCustomModuleCustomizer implements JsonMapperBuilderCustomizer {

  /**
   * Customize the mapper.
   *
   * @param builder the mapper builder
   */
  @Override
  public void customize(JsonMapper.Builder builder) {
    builder.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(Include.NON_NULL))
        .enable(SerializationFeature.INDENT_OUTPUT);
  }
}
