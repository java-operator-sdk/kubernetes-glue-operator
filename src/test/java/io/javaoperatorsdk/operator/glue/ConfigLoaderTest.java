package io.javaoperatorsdk.operator.glue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.smallrye.config.EnvConfigSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigLoaderTest {

  @Test
  void everythingIsOptional() {
    var config = ConfigLoader.load();

    assertThat(config.glueOperatorManagedGlueLabel()).isEmpty();
    assertThat(config.resourceLabelSelector()).isEmpty();
    assertThat(config.namespaces()).isEmpty();
    assertThat(config.healthPort()).isEmpty();
    assertThat(config.controllers().glue().selector()).isEmpty();
    assertThat(config.controllers().glueOperator().selector()).isEmpty();
  }

  @Test
  void readsProperties() {
    var config = ConfigLoader.load(Map.of(
        "glue.operator.controllers.glue.selector", "a=b,c=d",
        "glue.operator.controllers.glue-operator.namespaces", "ns1,ns2",
        "glue.operator.controllers.glue.retry.interval.initial", "100",
        "glue.operator.termination-timeout", "10s",
        "glue.operator.glue-operator-managed-glue-label.mylabel", "value",
        "glue.operator.resource-label-selector.apps/v1#Deployment", "mylabel=samplevalue"));

    assertThat(config.controllers().glue().selector()).contains("a=b,c=d");
    assertThat(config.controllers().glueOperator().namespaces()).contains(List.of("ns1", "ns2"));
    assertThat(config.controllers().glue().retry().interval().initial()).contains(100L);
    assertThat(config.terminationTimeout()).contains(Duration.ofSeconds(10));
    assertThat(config.glueOperatorManagedGlueLabel())
        .containsExactly(Map.entry("mylabel", "value"));
    assertThat(config.resourceLabelSelector())
        .containsExactly(Map.entry("apps/v1#Deployment", "mylabel=samplevalue"));
  }

  @Test
  void legacyPropertiesAreFallback() {
    var config = ConfigLoader.load(Map.of(
        "quarkus.operator-sdk.controllers.glue.selector", "legacy=true",
        "quarkus.operator-sdk.controllers.glue-operator.selector", "legacy=true",
        "glue.operator.controllers.glue-operator.selector", "current=true",
        "quarkus.http.port", "9090"));

    assertThat(config.controllers().glue().selector()).contains("legacy=true");
    assertThat(config.controllers().glueOperator().selector()).contains("current=true");
    assertThat(config.healthPort()).contains(9090);
  }

  @Test
  void readsEnvironmentVariables() {
    var config = ConfigLoader.load(new EnvConfigSource(Map.of(
        "GLUE_OPERATOR_CONTROLLERS_GLUE_SELECTOR", "current=true",
        "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_OPERATOR_SELECTOR", "legacy=true",
        "QUARKUS_OPERATOR_SDK_CONTROLLERS_GLUE_NAMESPACES", "JOSDK_WATCH_CURRENT",
        "glue.operator.resource-label-selector.v1#ConfigMap", "mylabel=samplevalue",
        // injected by Kubernetes for a service named 'glue-operator'
        "GLUE_OPERATOR_SERVICE_HOST", "10.0.0.1"), 1000));

    assertThat(config.controllers().glue().selector()).contains("current=true");
    assertThat(config.controllers().glue().namespaces()).contains(List.of("JOSDK_WATCH_CURRENT"));
    assertThat(config.controllers().glueOperator().selector()).contains("legacy=true");
    assertThat(config.resourceLabelSelector()).containsEntry("v1#ConfigMap", "mylabel=samplevalue");
  }

  @Test
  void findsOnlyLegacyNames() {
    var source = new EnvConfigSource(Map.of(
        "GLUE_OPERATOR_CONTROLLERS_GLUE_SELECTOR", "current=true",
        "QUARKUS_LOG_LEVEL", "DEBUG"), 1000);

    assertThat(ConfigLoader.legacyNames(List.of(source))).containsExactly("QUARKUS_LOG_LEVEL");
  }

  @ParameterizedTest
  @CsvSource({"10,PT10S", "500ms,PT0.5S", "10s,PT10S", "2M,PT2M", "1h30m,PT1H30M", "1d,P1D",
      "PT5M,PT5M"})
  void convertsDurations(String value, Duration expected) {
    assertThat(new ConfigLoader.DurationConverter().convert(value)).isEqualTo(expected);
  }

  @Test
  void invalidDurationIsRejected() {
    var converter = new ConfigLoader.DurationConverter();
    assertThatThrownBy(() -> converter.convert("soon"))
        .isInstanceOf(IllegalArgumentException.class);
  }

}
