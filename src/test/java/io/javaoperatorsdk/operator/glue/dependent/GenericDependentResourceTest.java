package io.javaoperatorsdk.operator.glue.dependent;

import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.Matcher;

import static io.javaoperatorsdk.operator.glue.ChildResourceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GenericDependentResourceTest {

  Glue glue = glue("glue-a", "shared");

  @Test
  @SuppressWarnings("unchecked")
  void withoutNamespaceSelectsResourceInNamespaceOfGlue() {
    var inOtherNamespace = configMap("shared", "other");
    inOtherNamespace.getMetadata().setNamespace("other-ns");
    var own = configMap("shared", "shared");
    var context = mock(Context.class);
    var dr = dependent(null, false);

    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(inOtherNamespace));
    assertThat(dr.selectTargetSecondaryResource(Set.of(), glue, context)).isEmpty();

    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(inOtherNamespace, own));
    assertThat(dr.selectTargetSecondaryResource(Set.of(), glue, context)).containsSame(own);
  }

  @Test
  @SuppressWarnings("unchecked")
  void selectsResourceInExplicitNamespace() {
    var inOtherNamespace = configMap("shared", "shared");
    inOtherNamespace.getMetadata().setNamespace("other-ns");
    var context = mock(Context.class);
    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(inOtherNamespace, configMap("shared", "shared")));

    assertThat(dependent("other-ns", false).selectTargetSecondaryResource(Set.of(), glue, context))
        .containsSame(inOtherNamespace);
  }

  @Test
  @SuppressWarnings("unchecked")
  void selectsClusterScopedResource() {
    var clusterScoped = configMap("shared", "shared");
    clusterScoped.getMetadata().setNamespace(null);
    var context = mock(Context.class);
    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(clusterScoped));

    assertThat(dependent(null, true).selectTargetSecondaryResource(Set.of(), glue, context))
        .containsSame(clusterScoped);
    // also if clusterScoped is not set, as before
    assertThat(dependent(null, false).selectTargetSecondaryResource(Set.of(), glue, context))
        .containsSame(clusterScoped);
  }

  @Test
  @SuppressWarnings("unchecked")
  void bulkResourceWithMatcherNoneDoesNotMatch() {
    var bulk = new GenericBulkDependentResource(null, GenericBulkDependentResourceTest.TEMPLATE,
        "bulk", false, Matcher.NONE);
    var actual = configMap("cm-1", "bulk");

    assertThat(bulk.match(actual, configMap("cm-1", "bulk"), glue, mock(Context.class))
        .matched()).isFalse();
  }

  private static GenericDependentResource dependent(String namespace, boolean clusterScoped) {
    return new GenericDependentResource(null, configMap("shared", "shared"), "shared", "shared",
        namespace, clusterScoped, Matcher.SSA);
  }
}
