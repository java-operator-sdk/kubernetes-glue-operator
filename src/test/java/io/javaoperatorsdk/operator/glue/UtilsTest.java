package io.javaoperatorsdk.operator.glue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.OwnerReferenceBuilder;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.processing.event.source.informer.Mappers;

import static io.javaoperatorsdk.operator.glue.ChildResourceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UtilsTest {


  @Test
  void getAPIVersionFromListResource() {
    String apiVersion = Utils.getApiVersionFromTemplate("""
        - apiVersion: v1
          kind: ConfigMap
          metadata:
             name: simple-glue-configmap-{i}
          data:
             key: "value1"
        """);

    assertThat(apiVersion).isEqualTo("v1");
  }

  @Test
  void getAPIVersionPFromResource() {
    String apiVersion = Utils.getApiVersionFromTemplate("""
        apiVersion: v1
        kind: ConfigMap
        metadata:
           name: simple-glue-configmap-{i}
        data:
           key: "value1"
        """);

    assertThat(apiVersion).isEqualTo("v1");
  }

  @Test
  void templateNameIsReadFromMetadata() {
    // labels before name, like in the alphabetical output of kubectl
    assertThat(Utils.getName(templateSpec("""
        apiVersion: v1
        kind: ConfigMap
        metadata:
          labels:
            app.kubernetes.io/name: myapp
          name: my-cm
        data:
          username: admin
        """))).isEqualTo("my-cm");
    assertThat(Utils.getName(templateSpec("""
        apiVersion: v1
        kind: ConfigMap
        metadata:
          name: "{parent.metadata.name}-cm" # templated
        """))).isEqualTo("{parent.metadata.name}-cm");
    assertThat(Utils.getName(templateSpec("""
        apiVersion: v1
        kind: ConfigMap
        metadata:
          name: 'my-cm'
        """))).isEqualTo("my-cm");
  }

  @Test
  void templateNamespaceIsReadFromMetadata() {
    var roleBinding = """
        apiVersion: rbac.authorization.k8s.io/v1
        kind: RoleBinding
        metadata:
          name: rb
        {#if parent.spec.namespaced}
          namespace: ns1
        {/if}
        roleRef:
          kind: Role
          name: role
        subjects:
          - kind: ServiceAccount
            name: sa
            namespace: other-ns
        """;
    assertThat(Utils.getNamespace(templateSpec(roleBinding))).contains("ns1");
    assertThat(Utils.getNamespace(templateSpec(roleBinding.replace("  namespace: ns1\n", ""))))
        .isEmpty();
  }

  @Test
  void templateNamespaceIsReadFromBulkItemMetadata() {
    assertThat(Utils.getNamespace(templateSpec("""
        items:
        {#for i in 3}
        - apiVersion: v1
          kind: ConfigMap
          metadata:
            name: cm-{i}
            namespace: ns1
          data:
            namespace: not-this
        {/for}
        """))).contains("ns1");
  }

  @Test
  void templateNameIsReadFromMetadataOfTheResource() {
    // a nested metadata (of the pod template) before the one of the resource
    assertThat(Utils.getName(templateSpec("""
        apiVersion: apps/v1
        kind: Deployment
        spec:
          template:
            metadata:
              labels:
                app: web
            spec:
              containers:
                - name: nginx
                  image: nginx
        metadata:
          name: web
        """))).isEqualTo("web");
    assertThat(Utils.getNamespace(templateSpec("""
        items:
        - apiVersion: v1
          kind: ConfigMap
          data:
            metadata:
              namespace: not-this
          metadata:
            name: cm-1
            {! a comment
            of more lines !}
            namespace: ns1
        """))).contains("ns1");
  }

  @Test
  void acyclicDependsOn() {
    var children = List.of(
        new DependentResourceSpec().setName("a").setDependsOn(List.of("b", "unknown")),
        new DependentResourceSpec().setName("b").setDependsOn(List.of("c")),
        new DependentResourceSpec().setName("c").setDependsOn(List.of("a")),
        new DependentResourceSpec().setName("d").setDependsOn(List.of("c")));
    var cycles = new ArrayList<List<String>>();

    var res = Utils.acyclicDependsOn(children, cycles::add);

    assertThat(cycles).containsExactly(List.of("a", "b", "c", "a"));
    assertThat(res).containsExactlyInAnyOrderEntriesOf(Map.of(
        "a", List.of("b"), "b", List.of("c"), "c", List.of(), "d", List.of("c")));
  }

  private static DependentResourceSpec templateSpec(String template) {
    return new DependentResourceSpec().setName("test").setResourceTemplate(template);
  }

  @Test
  void childResourceByOwnerReference() {
    var glue = glue("glue-a");

    assertThat(Utils.isChildResourceOf(ownedBy(configMap("cm", "cm"), "glue-a"), glue)).isTrue();
    assertThat(Utils.isChildResourceOf(ownedBy(configMap("cm", "cm"), "glue-b"), glue)).isFalse();

    var inOtherNamespace = ownedBy(configMap("cm", "cm"), "glue-a");
    inOtherNamespace.getMetadata().setNamespace("other");
    assertThat(Utils.isChildResourceOf(inOtherNamespace, glue)).isFalse();

    var ownedByOtherKind = configMap("cm", "cm");
    ownedByOtherKind.getMetadata().setOwnerReferences(List.of(new OwnerReferenceBuilder()
        .withApiVersion("v1").withKind("ConfigMap").withName("glue-a").withUid("x").build()));
    assertThat(Utils.isChildResourceOf(ownedByOtherKind, glue)).isFalse();
  }

  @Test
  void childResourceByPrimaryAnnotations() {
    var glue = glue("glue-a");

    assertThat(Utils.isChildResourceOf(
        annotatedWithPrimary(configMap("cm", "cm"), "glue-a", NAMESPACE), glue)).isTrue();
    assertThat(Utils.isChildResourceOf(
        annotatedWithPrimary(configMap("cm", "cm"), "glue-b", NAMESPACE), glue)).isFalse();
    assertThat(Utils.isChildResourceOf(
        annotatedWithPrimary(configMap("cm", "cm"), "glue-a", "other"), glue)).isFalse();

    var otherPrimaryType = annotatedWithPrimary(configMap("cm", "cm"), "glue-a", NAMESPACE);
    otherPrimaryType.getMetadata().getAnnotations()
        .put(Mappers.DEFAULT_ANNOTATION_FOR_PRIMARY_TYPE, "example.com/v1/Other");
    assertThat(Utils.isChildResourceOf(otherPrimaryType, glue)).isFalse();

    assertThat(Utils.isChildResourceOf(configMap("cm", "cm"), glue)).isFalse();
  }

  @Test
  @SuppressWarnings("unchecked")
  void actualResourcesIgnoreSameNamedChildOfAnotherGlue() {
    var glueB = glue("glue-b", "configMap1");
    // Glue A has a child with the same dependent name, and Glue B lists it as related resource
    var childOfA = ownedBy(configMap("cm-a", "configMap1"), "glue-a");
    var childOfB = ownedBy(configMap("cm-b", "configMap1"), "glue-b");
    var context = mock(Context.class);

    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(childOfA));
    assertThat(Utils.getActualResourcesByNameInWorkflow(context, glueB)).isEmpty();

    when(context.getSecondaryResources(GenericKubernetesResource.class))
        .thenReturn(Set.of(childOfA, childOfB));
    assertThat(Utils.getActualResourcesByNameInWorkflow(context, glueB))
        .containsExactly(Map.entry("configMap1", childOfB));
  }

}
