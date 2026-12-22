package io.javaoperatorsdk.operator.glue.reconciler.glue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.javaoperatorsdk.operator.api.config.informer.InformerEventSourceConfiguration;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.glue.ControllerConfig;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.RelatedResourceSpec;
import io.javaoperatorsdk.operator.processing.GroupVersionKind;
import io.javaoperatorsdk.operator.processing.event.EventSourceRetriever;
import io.javaoperatorsdk.operator.processing.event.ResourceID;
import io.javaoperatorsdk.operator.processing.event.source.SecondaryToPrimaryMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class InformerRegisterTest {


  public static final String LABEL_SELECTOR = "myapp=true";
  public static final String GLUE_NAMESPACE = "glue-ns";

  @Test
  @SuppressWarnings("unchecked")
  void registersInformerWithLabelSelectorIfConfigured() {
    var gvk = GroupVersionKind.gvkFor(ConfigMap.class);
    var labelSelectors = Map.of(InformerRegister.toSimpleString(gvk),
        LABEL_SELECTOR);
    var config = Mockito.mock(ControllerConfig.class);
    when(config.resourceLabelSelector()).thenReturn(labelSelectors);
    var informerProducer = mock(InformerProducer.class);
    var register = new InformerRegister(informerProducer, config);
    var mockContext = mock(Context.class);
    var mockEventSourceRetriever = mock(EventSourceRetriever.class);
    when(mockContext.eventSourceRetriever()).thenReturn(mockEventSourceRetriever);

    register.registerInformer(mockContext, gvk, testGlue());

    verify(informerProducer).createInformer(argThat(c -> {
      assertThat(c.getInformerConfig().getLabelSelector()).isEqualTo(LABEL_SELECTOR);
      return true;
    }), any());
  }


  @Test
  void gvkToSimpleString() {
    assertThat(InformerRegister.toSimpleString(new GroupVersionKind("apps", "v1", "Deployment")))
        .isEqualTo("apps/v1#Deployment");
    assertThat(InformerRegister.toSimpleString(new GroupVersionKind("v1", "ConfigMap")))
        .isEqualTo("v1#ConfigMap");
  }

  @Test
  void clusterScopedRelatedResourceIsMappedToGlue() {
    var glue = testGlue();
    var related = new RelatedResourceSpec()
        .setName("ns")
        .setApiVersion("v1")
        .setKind("Namespace")
        .setResourceNames(List.of("default"));
    related.setClusterScoped(true);

    var mapper = registerRelatedAndCaptureMapper(glue, related);

    assertThat(mapper.toPrimaryResourceIDs(resource("v1", "Namespace", "default", null)))
        .containsExactly(ResourceID.fromResource(glue));
  }

  @Test
  void namespacedRelatedResourceIsMappedToGlue() {
    var glue = testGlue();
    var defaultNamespace = new RelatedResourceSpec()
        .setName("cm").setApiVersion("v1").setKind("ConfigMap")
        .setResourceNames(List.of("cm1"));
    var otherNamespace = new RelatedResourceSpec()
        .setName("cm").setApiVersion("v1").setKind("ConfigMap")
        .setResourceNames(List.of("cm2")).setNamespace("other");

    var mapper = registerRelatedAndCaptureMapper(glue, defaultNamespace, otherNamespace);

    assertThat(mapper.toPrimaryResourceIDs(resource("v1", "ConfigMap", "cm1", GLUE_NAMESPACE)))
        .containsExactly(ResourceID.fromResource(glue));
    assertThat(mapper.toPrimaryResourceIDs(resource("v1", "ConfigMap", "cm2", "other")))
        .containsExactly(ResourceID.fromResource(glue));
    assertThat(mapper.toPrimaryResourceIDs(resource("v1", "ConfigMap", "cm2", GLUE_NAMESPACE)))
        .isEmpty();
  }

  /** Registers the related resources (all of the same GVK) and returns the informer's mapper. */
  @SuppressWarnings("unchecked")
  private SecondaryToPrimaryMapper<GenericKubernetesResource> registerRelatedAndCaptureMapper(
      Glue glue, RelatedResourceSpec... related) {
    var config = mock(ControllerConfig.class);
    when(config.resourceLabelSelector()).thenReturn(Map.of());
    var informerProducer = mock(InformerProducer.class);
    var register = new InformerRegister(informerProducer, config);
    var mockContext = mock(Context.class);
    when(mockContext.eventSourceRetriever()).thenReturn(mock(EventSourceRetriever.class));

    for (var r : related) {
      register.registerInformerForRelatedResource(mockContext, glue, r);
    }

    var configCaptor = ArgumentCaptor.forClass(InformerEventSourceConfiguration.class);
    verify(informerProducer, times(related.length)).createInformer(configCaptor.capture(), any());
    return configCaptor.getValue().getSecondaryToPrimaryMapper();
  }

  private static GenericKubernetesResource resource(String apiVersion, String kind, String name,
      String namespace) {
    var res = new GenericKubernetesResource();
    res.setApiVersion(apiVersion);
    res.setKind(kind);
    res.setMetadata(new ObjectMetaBuilder().withName(name).withNamespace(namespace).build());
    return res;
  }

  Glue testGlue() {
    Glue glue = new Glue();
    glue.setMetadata(new ObjectMetaBuilder()
        .withName("test1")
        .withNamespace(GLUE_NAMESPACE)
        .build());
    return glue;
  }

}
