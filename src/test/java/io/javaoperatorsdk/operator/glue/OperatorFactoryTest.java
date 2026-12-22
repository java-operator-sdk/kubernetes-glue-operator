package io.javaoperatorsdk.operator.glue;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.operator.GlueOperator;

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

  @SuppressWarnings("unchecked")
  private static <T> SharedIndexInformer<T> informer(Class<T> type, boolean synced) {
    SharedIndexInformer<T> informer = mock(SharedIndexInformer.class);
    when(informer.getApiTypeClass()).thenReturn(type);
    when(informer.hasSynced()).thenReturn(synced);
    return informer;
  }

}
