package io.javaoperatorsdk.operator.glue.dependent;

import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.glue.customresource.glue.Matcher;

import static io.javaoperatorsdk.operator.glue.ChildResourceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GenericBulkDependentResourceTest {

  static final String TEMPLATE = """
      items:
      - apiVersion: v1
        kind: ConfigMap
        metadata:
          name: cm-1
      """;

  @Test
  @SuppressWarnings("unchecked")
  void secondaryResourcesContainOnlyOwnBulkChildren() {
    var glueB = glue("glue-b", "bulk");
    // same dependent name, but a child of Glue A that Glue B lists as a related resource
    var childOfA = ownedBy(configMap("cm-a", "bulk"), "glue-a");
    var gcChildOfB = ownedBy(configMap("cm-1", "bulk"), "glue-b");
    var nonGcChildOfB =
        annotatedWithPrimary(configMap("cm-2", "bulk"), "glue-b", NAMESPACE);
    var context = mock(Context.class);
    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(childOfA, gcChildOfB, nonGcChildOfB));

    var bulk = new GenericBulkDependentResource(null, TEMPLATE, "bulk", false, Matcher.SSA);

    assertThat(bulk.getSecondaryResources(glueB, context))
        .containsOnlyKeys("cm-1", "cm-2");
  }
}
