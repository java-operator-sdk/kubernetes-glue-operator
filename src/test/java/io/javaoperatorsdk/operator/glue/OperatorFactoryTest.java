package io.javaoperatorsdk.operator.glue;

import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.javaoperatorsdk.operator.RegisteredController;
import io.javaoperatorsdk.operator.api.config.ControllerConfiguration;
import io.javaoperatorsdk.operator.config.loader.provider.PropertiesConfigProvider;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.operator.GlueOperator;
import io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OperatorFactoryTest {

  private static final Exception ERROR = new RuntimeException("test");

  @Test
  void onlyErrorsOfPrimaryResourceInformersAreFatal() {
    assertThat(OperatorFactory.isFatal(informer(Glue.class, true), ERROR)).isTrue();
    assertThat(OperatorFactory.isFatal(informer(GlueOperator.class, true), ERROR)).isTrue();
    assertThat(OperatorFactory.isFatal(informer(GenericKubernetesResource.class, true), ERROR))
        .isFalse();
  }

  @Test
  void regularStopAndStartupErrorAreNotFatal() {
    assertThat(OperatorFactory.isFatal(informer(Glue.class, true), null)).isFalse();
    assertThat(OperatorFactory.isFatal(informer(Glue.class, false), ERROR)).isFalse();
  }

  @Test
  @SuppressWarnings({"unchecked", "rawtypes"})
  void genericOptionsArePrefixedWithGlue() {
    var properties = new Properties();
    properties.putAll(Map.of(
        "glue.reconciliation.concurrent-threads", "3",
        "glue.controller.glue.label-selector", "a=b",
        "glue.controller.glue-operator.label-selector", "c=d",
        // the default prefix of Java Operator SDK is not used
        "josdk.reconciliation.concurrent-threads", "7",
        "josdk.controller.glue.label-selector", "ignored=true"));
    var provider = new PropertiesConfigProvider(properties);

    try (var client = new KubernetesClientBuilder().build()) {
      var operator = OperatorFactory.create(new ControllerConfig(provider), provider, client);

      assertThat(operator.getConfigurationService().concurrentReconciliationThreads())
          .isEqualTo(3);
      assertThat(operator.getRegisteredControllers().stream()
          .map(RegisteredController::getConfiguration)
          .collect(Collectors.toMap(ControllerConfiguration::getName,
              c -> c.getInformerConfig().getLabelSelector())))
          .containsExactlyInAnyOrderEntriesOf(Map.of(
              GlueReconciler.GLUE_RECONCILER_NAME, "a=b",
              GlueOperatorReconciler.GLUE_OPERATOR_RECONCILER_NAME, "c=d"));
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> SharedIndexInformer<T> informer(Class<T> type, boolean synced) {
    SharedIndexInformer<T> informer = mock(SharedIndexInformer.class);
    when(informer.getApiTypeClass()).thenReturn(type);
    when(informer.hasSynced()).thenReturn(synced);
    return informer;
  }

}
