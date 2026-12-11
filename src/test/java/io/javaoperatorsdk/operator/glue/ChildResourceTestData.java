package io.javaoperatorsdk.operator.glue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.OwnerReferenceBuilder;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.GlueSpec;
import io.javaoperatorsdk.operator.processing.GroupVersionKind;
import io.javaoperatorsdk.operator.processing.event.source.informer.Mappers;

import static io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler.DEPENDENT_NAME_ANNOTATION_KEY;

/** Builders for Glues and their (GC and non-GC) child resources, for plain unit tests. */
public class ChildResourceTestData {

  public static final String NAMESPACE = "default";

  private ChildResourceTestData() {}

  public static Glue glue(String name, String... childNames) {
    var glue = new Glue();
    glue.setMetadata(new ObjectMetaBuilder().withName(name).withNamespace(NAMESPACE).build());
    var spec = new GlueSpec();
    spec.setChildResources(List.of(childNames).stream()
        .map(n -> new DependentResourceSpec().setName(n)).toList());
    glue.setSpec(spec);
    return glue;
  }

  /** A ConfigMap as created by a Glue for the child resource named {@code dependentName}. */
  public static GenericKubernetesResource configMap(String name, String dependentName) {
    var res = new GenericKubernetesResource();
    res.setApiVersion("v1");
    res.setKind("ConfigMap");
    res.setMetadata(new ObjectMetaBuilder().withName(name).withNamespace(NAMESPACE)
        .withAnnotations(new HashMap<>(Map.of(DEPENDENT_NAME_ANNOTATION_KEY, dependentName)))
        .build());
    return res;
  }

  /** Marks the resource as a garbage collected child: owner reference to the Glue. */
  public static GenericKubernetesResource ownedBy(GenericKubernetesResource res,
      String glueName) {
    res.getMetadata().setOwnerReferences(List.of(new OwnerReferenceBuilder()
        .withApiVersion(HasMetadata.getApiVersion(Glue.class))
        .withKind(HasMetadata.getKind(Glue.class))
        .withName(glueName)
        .withUid("uid-" + glueName)
        .build()));
    return res;
  }

  /** Marks the resource as a non garbage collected child: JOSDK primary annotations. */
  public static GenericKubernetesResource annotatedWithPrimary(GenericKubernetesResource res,
      String glueName, String glueNamespace) {
    var annotations = res.getMetadata().getAnnotations();
    annotations.put(Mappers.DEFAULT_ANNOTATION_FOR_NAME, glueName);
    annotations.put(Mappers.DEFAULT_ANNOTATION_FOR_NAMESPACE, glueNamespace);
    annotations.put(Mappers.DEFAULT_ANNOTATION_FOR_PRIMARY_TYPE,
        GroupVersionKind.gvkFor(Glue.class).toGVKString());
    return res;
  }
}
