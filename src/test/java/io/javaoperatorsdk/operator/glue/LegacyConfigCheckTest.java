package io.javaoperatorsdk.operator.glue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyConfigCheckTest {

  @ParameterizedTest
  @ValueSource(strings = {
      "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_SELECTOR",
      "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_OPERATOR_NAMESPACES",
      "QUARKUS_OPERATOR_SDK_NAMESPACES",
      "quarkus.operator-sdk.controllers.glue.selector",
      "quarkus.operator-sdk.controllers.glue.field-selectors",
      "GLUE_OPERATOR_GLUE_OPERATOR_MANAGED_GLUE_LABEL_MYLABEL",
      "glue.operator.resource-label-selector.v1#ConfigMap"})
  void failsForPropertiesLimitingTheScope(String name) {
    var properties = Map.of(name, "value");

    assertThatThrownBy(() -> LegacyConfigCheck.failIfScopeIsLimited(properties))
        .isInstanceOf(GlueException.class)
        .hasMessageContaining(name);
  }

  @Test
  void otherPropertiesAreAccepted() {
    var properties = Map.of(
        // from the deployment manifest of the previous versions
        "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_NAMESPACES", "JOSDK_ALL_NAMESPACES",
        "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_OPERATOR_SELECTOR", "",
        "QUARKUS_LOG_LEVEL", "DEBUG",
        "JOSDK_CONTROLLER_GLUE_LABEL_SELECTOR", "a=b",
        "GLUE_OPERATOR_GLUE_OPERATOR_MANAGED_GLUE_LABEL", "a=b",
        "glue.operator.resource-label-selector", "v1#ConfigMap=a=b");

    assertThatCode(() -> LegacyConfigCheck.failIfScopeIsLimited(properties))
        .doesNotThrowAnyException();
  }

}
