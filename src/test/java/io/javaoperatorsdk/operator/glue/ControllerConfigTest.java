package io.javaoperatorsdk.operator.glue;

import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import io.javaoperatorsdk.operator.config.loader.provider.PropertiesConfigProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ControllerConfigTest {

  @Test
  void everythingIsOptional() {
    var config = config(Map.of());

    assertThat(config.glueOperatorManagedGlueLabel()).isEmpty();
    assertThat(config.resourceLabelSelector()).isEmpty();
    assertThat(config.healthPort()).isEqualTo(ControllerConfig.DEFAULT_HEALTH_PORT);
  }

  @Test
  void readsValues() {
    var config = config(Map.of(
        ControllerConfig.MANAGED_GLUE_LABEL_KEY, "label1=value1, label2=",
        ControllerConfig.RESOURCE_LABEL_SELECTOR_KEY,
        "v1#ConfigMap=a=b,c!=d; apps/v1#Deployment=e in (f,g);",
        ControllerConfig.HEALTH_PORT_KEY, "9090"));

    assertThat(config.glueOperatorManagedGlueLabel())
        .containsExactly(Map.entry("label1", "value1"), Map.entry("label2", ""));
    assertThat(config.resourceLabelSelector())
        .containsExactly(Map.entry("v1#ConfigMap", "a=b,c!=d"),
            Map.entry("apps/v1#Deployment", "e in (f,g)"));
    assertThat(config.healthPort()).isEqualTo(9090);
  }

  @Test
  void invalidEntryIsRejected() {
    var values = Map.of(ControllerConfig.MANAGED_GLUE_LABEL_KEY, "label1");

    assertThatThrownBy(() -> config(values)).isInstanceOf(GlueException.class)
        .hasMessageContaining(ControllerConfig.MANAGED_GLUE_LABEL_KEY);
  }

  private static ControllerConfig config(Map<String, String> values) {
    var properties = new Properties();
    properties.putAll(values);
    return ControllerConfig.from(new PropertiesConfigProvider(properties));
  }

}
