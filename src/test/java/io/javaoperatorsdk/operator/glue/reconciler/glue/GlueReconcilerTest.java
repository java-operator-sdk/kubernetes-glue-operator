package io.javaoperatorsdk.operator.glue.reconciler.glue;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NamespaceableResource;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.dependent.GarbageCollected;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.RelatedResourceSpec;
import io.javaoperatorsdk.operator.glue.dependent.GenericBulkDependentResource;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;
import io.javaoperatorsdk.operator.glue.templating.GenericTemplateHandler;
import io.javaoperatorsdk.operator.processing.event.EventSourceRetriever;
import io.javaoperatorsdk.operator.processing.event.source.informer.InformerEventSource;

import static io.javaoperatorsdk.operator.glue.ChildResourceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GlueReconcilerTest {

  @Test
  @SuppressWarnings("unchecked")
  void doesNotDeleteChildOfAnotherGlueUsedAsRelatedResource() {
    // Glue B lists Glue A's child as a related resource, so it is one of B's secondary resources
    // and carries A's resource-name annotation.
    var glueB = glue("glue-b", "cmOfB");
    var gcChildOfA = ownedBy(configMap("shared-cm", "cmOfA"), "glue-a");
    var nonGcChildOfA =
        annotatedWithPrimary(configMap("shared-cm-2", "cm2OfA"), "glue-a", NAMESPACE);
    var context = mock(Context.class);
    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(gcChildOfA, nonGcChildOfA));
    var client = mock(KubernetesClient.class);
    when(context.getClient()).thenReturn(client);

    reconciler().cleanupRemovedResourcesFromWorkflow(context, glueB);

    verify(client, never()).resource(any(HasMetadata.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void deletesOwnChildRemovedFromSpec() {
    var glue = glue("glue-a", "stillPresent");
    var kept = ownedBy(configMap("kept", "stillPresent"), "glue-a");
    var gcChild = ownedBy(configMap("removed-gc", "removedGC"), "glue-a");
    var nonGcChild =
        annotatedWithPrimary(configMap("removed-non-gc", "removedNonGC"), "glue-a", NAMESPACE);
    var context = mock(Context.class);
    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(kept, gcChild, nonGcChild));
    var client = mock(KubernetesClient.class);
    var resourceOp = mock(NamespaceableResource.class);
    when(client.resource(any(GenericKubernetesResource.class))).thenReturn(resourceOp);
    when(context.getClient()).thenReturn(client);

    reconciler().cleanupRemovedResourcesFromWorkflow(context, glue);

    verify(client).resource(gcChild);
    verify(client).resource(nonGcChild);
    verify(client, never()).resource(kept);
    verify(resourceOp, times(2)).delete();
  }

  @Test
  @SuppressWarnings("unchecked")
  void dependsOnCanReferenceChildDeclaredLater() {
    var glue = glue("glue-a");
    glue.getSpec().setChildResources(List.of(
        configMapSpec("first").setDependsOn(List.of("second")),
        configMapSpec("second")));

    var workflow = workflowReconciler().buildWorkflowAndRegisterInformers(glue,
        mock(Context.class));

    assertThat(workflow.getDependentResourcesByName()).containsOnlyKeys("first", "second");
  }

  @Test
  @SuppressWarnings("unchecked")
  void bulkResourceWithDependsOnIsBulk() {
    var glue = glue("glue-a");
    var bulk = new DependentResourceSpec().setName("bulk").setResourceTemplate("""
        items:
        - apiVersion: v1
          kind: ConfigMap
          metadata:
            name: cm-1
        """).setDependsOn(List.of("cm"));
    bulk.setBulk(true);
    glue.getSpec().setChildResources(List.of(configMapSpec("cm"), bulk));

    var workflow = workflowReconciler().buildWorkflowAndRegisterInformers(glue,
        mock(Context.class));

    assertThat(workflow.getDependentResourcesByName().get("bulk"))
        .isInstanceOf(GenericBulkDependentResource.class)
        .isNotInstanceOf(GarbageCollected.class);
  }

  @Test
  @SuppressWarnings("unchecked")
  void parentNotInCacheIsEmpty() {
    var glue = glue("glue-a");
    glue.getSpec().setRelatedResources(List.of(new RelatedResourceSpec()
        .setName(GlueOperatorReconciler.PARENT_RELATED_RESOURCE_NAME)
        .setApiVersion("v1").setKind("ConfigMap")
        .setResourceNames(List.of("deleted-parent"))));
    var context = mock(Context.class);
    var eventSourceRetriever = mock(EventSourceRetriever.class);
    var informer = mock(InformerEventSource.class);
    when(context.eventSourceRetriever()).thenReturn(eventSourceRetriever);
    when(eventSourceRetriever.getEventSourceFor(eq(GenericKubernetesResource.class), anyString()))
        .thenReturn(informer);
    when(informer.get(any())).thenReturn(Optional.empty());

    assertThat(reconciler().getParentRelatedResource(glue, context)).isEmpty();
  }

  static GlueReconciler reconciler() {
    return new GlueReconciler(null, null, null);
  }

  static GlueReconciler workflowReconciler() {
    return new GlueReconciler(null, mock(InformerRegister.class), new GenericTemplateHandler());
  }

  static DependentResourceSpec configMapSpec(String name) {
    return new DependentResourceSpec().setName(name)
        .setResource(configMap("cm-" + name, name));
  }
}
