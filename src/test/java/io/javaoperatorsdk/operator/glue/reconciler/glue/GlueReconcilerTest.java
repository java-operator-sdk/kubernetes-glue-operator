package io.javaoperatorsdk.operator.glue.reconciler.glue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NamespaceableResource;
import io.javaoperatorsdk.operator.api.reconciler.Context;

import static io.javaoperatorsdk.operator.glue.ChildResourceTestData.*;
import static org.mockito.ArgumentMatchers.any;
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

  static GlueReconciler reconciler() {
    return new GlueReconciler(null, null, null);
  }
}
