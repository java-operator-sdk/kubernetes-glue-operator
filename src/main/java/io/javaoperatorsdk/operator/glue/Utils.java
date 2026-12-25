package io.javaoperatorsdk.operator.glue;

import java.util.*;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.RelatedResourceSpec;
import io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler;
import io.javaoperatorsdk.operator.processing.GroupVersionKind;
import io.javaoperatorsdk.operator.processing.event.ResourceID;
import io.javaoperatorsdk.operator.processing.event.source.informer.InformerEventSource;
import io.javaoperatorsdk.operator.processing.event.source.informer.Mappers;

public class Utils {

  private static final Logger log = LoggerFactory.getLogger(Utils.class);

  public static final String RESOURCE_NAME_DELIMITER = "#";

  private static final String GLUE_KIND = HasMetadata.getKind(Glue.class);
  private static final String GLUE_API_VERSION = HasMetadata.getApiVersion(Glue.class);
  private static final String GLUE_GVK_STRING = GroupVersionKind.gvkFor(Glue.class).toGVKString();

  private Utils() {}

  public static Map<String, GenericKubernetesResource> getActualResourcesByNameInWorkflow(
      Context<Glue> context, Glue glue) {
    var secondaryResources = context.getSecondaryResources(GenericKubernetesResource.class);
    Map<String, GenericKubernetesResource> res = new HashMap<>();
    secondaryResources.stream().filter(sr -> isChildResourceOf(sr, glue)).forEach(sr -> {
      var dependentSpec = glue.getSpec().getChildResources().stream()
          .filter(r ->
      // comparing the name from annotation since the resource name might be templated in spec
      // therefore "Utils.getName(relatedResourceSpec).equals(sr.getMetadata().getName())" would not
      // work
      r.getName()
          .equals(
              sr.getMetadata().getAnnotations().get(GlueReconciler.DEPENDENT_NAME_ANNOTATION_KEY)))
          .findFirst();
      dependentSpec.ifPresent(spec -> res.put(spec.getName(), sr));
    });

    glue.getSpec().getRelatedResources().forEach(r -> {
      var relatedResources = getRelatedResources(glue, r, context);
      if (relatedResources.size() == 1) {
        var resourceEntry = relatedResources.entrySet().iterator().next();
        res.put(r.getName(), resourceEntry.getValue());

      } else {
        relatedResources.forEach((resourceName, resource) -> res
            .put(r.getName() + RESOURCE_NAME_DELIMITER + resourceName, resource));
      }
    });

    return res;
  }

  @SuppressWarnings("unchecked")
  public static Map<String, GenericKubernetesResource> getRelatedResources(Glue glue,
      RelatedResourceSpec relatedResourceSpec,
      Context<?> context) {
    var gvk =
        new GroupVersionKind(relatedResourceSpec.getApiVersion(), relatedResourceSpec.getKind());
    log.trace("Getting event source for gvk: {}", gvk);
    var es =
        (InformerEventSource<GenericKubernetesResource, Glue>) context
            .eventSourceRetriever()
            .getEventSourceFor(GenericKubernetesResource.class, gvk.toString());

    var namespace = relatedResourceNamespace(glue, relatedResourceSpec);

    var res = new HashMap<String, GenericKubernetesResource>();

    relatedResourceSpec.getResourceNames()
        .forEach(r -> res.put(r, es.get(new ResourceID(r, namespace)).orElse(null)));
    return res;
  }

  /**
   * Namespace of a related resource: {@code null} if cluster scoped, otherwise the namespace from
   * the spec, defaulting to the namespace of the Glue.
   */
  public static String relatedResourceNamespace(Glue glue, RelatedResourceSpec spec) {
    if (spec.isClusterScoped()) {
      return null;
    }
    return spec.getNamespace() == null ? glue.getMetadata().getNamespace() : spec.getNamespace();
  }

  /**
   * Whether the resource was created by the Glue as one of its child resources. Garbage collected
   * children have an owner reference to the Glue, the others have the JOSDK primary annotations.
   * The resource-name annotation alone is not enough: the child of another Glue carries it too, and
   * it is among the secondary resources of this Glue if this Glue lists it as a related resource.
   */
  public static boolean isChildResourceOf(HasMetadata resource, Glue glue) {
    var metadata = resource.getMetadata();
    var glueName = glue.getMetadata().getName();
    var glueNamespace = glue.getMetadata().getNamespace();

    boolean ownedByGlue = Objects.equals(metadata.getNamespace(), glueNamespace)
        && metadata.getOwnerReferences().stream()
            .anyMatch(o -> GLUE_KIND.equals(o.getKind())
                && GLUE_API_VERSION.equals(o.getApiVersion())
                && glueName.equals(o.getName()));
    if (ownedByGlue) {
      return true;
    }

    var annotations = metadata.getAnnotations();
    var primaryType = annotations.get(Mappers.DEFAULT_ANNOTATION_FOR_PRIMARY_TYPE);
    return glueName.equals(annotations.get(Mappers.DEFAULT_ANNOTATION_FOR_NAME))
        && Objects.equals(glueNamespace, annotations.get(Mappers.DEFAULT_ANNOTATION_FOR_NAMESPACE))
        && (primaryType == null || GLUE_GVK_STRING.equals(primaryType));
  }

  /**
   * The dependsOn relations of the child resources by name, without unknown names and without the
   * relations that would close a cycle, so a workflow can be built (and cleaned up) for any spec.
   * Each cycle found is passed to {@code onCycle}, like {@code [a, b, a]}.
   */
  public static Map<String, List<String>> acyclicDependsOn(List<DependentResourceSpec> children,
      Consumer<List<String>> onCycle) {
    Map<String, List<String>> dependsOn = new LinkedHashMap<>();
    children.forEach(c -> dependsOn.putIfAbsent(c.getName(), c.getDependsOn()));
    Map<String, List<String>> res = new HashMap<>();
    var path = new ArrayList<String>();
    dependsOn.keySet().forEach(n -> visitDependsOn(n, dependsOn, path, res, onCycle));
    return res;
  }

  private static void visitDependsOn(String name, Map<String, List<String>> dependsOn,
      List<String> path, Map<String, List<String>> res, Consumer<List<String>> onCycle) {
    if (res.containsKey(name)) {
      return;
    }
    path.add(name);
    var relations = new ArrayList<String>();
    for (var dependency : dependsOn.get(name)) {
      if (!dependsOn.containsKey(dependency)) {
        continue;
      }
      int index = path.indexOf(dependency);
      if (index >= 0) {
        var cycle = new ArrayList<>(path.subList(index, path.size()));
        cycle.add(dependency);
        onCycle.accept(cycle);
        continue;
      }
      visitDependsOn(dependency, dependsOn, path, res, onCycle);
      relations.add(dependency);
    }
    path.remove(path.size() - 1);
    res.put(name, relations);
  }

  public static GenericKubernetesResource getResourceForSSAFrom(
      GenericKubernetesResource resourceFromServer) {
    var res = new GenericKubernetesResource();
    res.setKind(resourceFromServer.getKind());
    res.setApiVersion(resourceFromServer.getApiVersion());
    res.setMetadata(new ObjectMetaBuilder()
        .withName(resourceFromServer.getMetadata().getName())
        .withNamespace(resourceFromServer.getMetadata().getNamespace())
        .build());
    return res;
  }

  public static GroupVersionKind getGVK(DependentResourceSpec spec) {
    return new GroupVersionKind(getApiVersion(spec), getKind(spec));
  }

  public static String getName(DependentResourceSpec spec) {
    if (spec.getResource() != null) {
      return spec.getResource().getMetadata().getName();
    } else {
      return getMetadataPropertyValueFromTemplate(spec.getResourceTemplate(), "name")
          .orElseThrow(() -> new IllegalArgumentException(
              "Template does not contain metadata.name. " + spec.getResourceTemplate()));
    }
  }

  public static String getApiVersion(DependentResourceSpec spec) {
    if (spec.getResource() != null) {
      return spec.getResource().getApiVersion();
    } else {
      return getPropertyValueFromTemplate(spec.getResourceTemplate(), "apiVersion");
    }
  }

  public static String getKind(DependentResourceSpec spec) {
    if (spec.getResource() != null) {
      return spec.getResource().getKind();
    } else {
      return getPropertyValueFromTemplate(spec.getResourceTemplate(), "kind");
    }
  }

  public static Optional<String> getNamespace(DependentResourceSpec spec) {
    if (spec.getResource() != null) {
      return Optional.ofNullable(spec.getResource().getMetadata().getNamespace());
    } else {
      return getMetadataPropertyValueFromTemplate(spec.getResourceTemplate(), "namespace");
    }
  }

  /**
   * Reads a direct child of the first {@code metadata:} block of a template. The template is not
   * parsed as YAML, since before rendering it is not valid YAML. Lines of Qute section tags (like
   * <code>{#if ...}</code>) are skipped. Surrounding quotes are removed from the value.
   */
  static Optional<String> getMetadataPropertyValueFromTemplate(String resourceTemplate,
      String property) {
    var key = property + ":";
    // keys of the resource itself, nested metadata blocks (like spec.template.metadata) are ignored
    int rootIndent = -1;
    boolean bulkItems = false;
    int metadataIndent = -1;
    int childIndent = -1;
    boolean inQuteComment = false;
    for (var line : resourceTemplate.lines().toList()) {
      var content = line.strip();
      if (inQuteComment) {
        inQuteComment = !content.contains("!}");
        continue;
      }
      if (content.startsWith("{!") && !content.contains("!}")) {
        inQuteComment = true;
        continue;
      }
      if (content.isEmpty() || content.startsWith("#") || isQuteSectionTag(content)) {
        continue;
      }
      int indent = indentation(line);
      var keyValue = content.startsWith("- ") ? content.substring(2).strip() : content;
      if (rootIndent < 0 || bulkItems) {
        // the resources of a bulk template are the items of a list
        bulkItems = rootIndent < 0 && withoutComment(keyValue).equals("items:");
        rootIndent = indent;
        if (bulkItems) {
          continue;
        }
      }
      if (metadataIndent < 0) {
        if (indent == rootIndent && withoutComment(keyValue).equals("metadata:")) {
          metadataIndent = indent;
        }
        continue;
      }
      if (indent <= metadataIndent) {
        break;
      }
      if (childIndent < 0) {
        childIndent = indent;
      }
      if (indent == childIndent && keyValue.startsWith(key)) {
        return Optional.of(unquote(withoutComment(keyValue.substring(key.length()))));
      }
    }
    return Optional.empty();
  }

  private static boolean isQuteSectionTag(String content) {
    return content.startsWith("{#") || content.startsWith("{/") || content.startsWith("{!");
  }

  /** Indentation of the key, a list item marker ("- ") counts as indentation. */
  private static int indentation(String line) {
    int i = 0;
    while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '-')) {
      if (line.charAt(i) == '-' && (i + 1 >= line.length() || line.charAt(i + 1) != ' ')) {
        break;
      }
      i++;
    }
    return i;
  }

  private static String withoutComment(String value) {
    var trimmed = value.strip();
    if (trimmed.startsWith("\"") || trimmed.startsWith("'")) {
      int closingQuote = trimmed.indexOf(trimmed.charAt(0), 1);
      return closingQuote < 0 ? trimmed : trimmed.substring(0, closingQuote + 1);
    }
    int comment = trimmed.indexOf(" #");
    return comment < 0 ? trimmed : trimmed.substring(0, comment).strip();
  }

  private static String unquote(String value) {
    if (value.length() >= 2
        && ((value.startsWith("\"") && value.endsWith("\""))
            || (value.startsWith("'") && value.endsWith("'")))) {
      return value.substring(1, value.length() - 1);
    }
    return value;
  }

  public static String getApiVersionFromTemplate(String resourceTemplate) {
    return getPropertyValueFromTemplate(resourceTemplate, "apiVersion");
  }

  public static String getKindFromTemplate(String resourceTemplate) {
    return getPropertyValueFromTemplate(resourceTemplate, "kind");
  }

  private static Optional<String> getOptionalPropertyValueFromTemplate(String resourceTemplate,
      String property) {
    var finalProp = property + ":";
    var targetLine = resourceTemplate.lines().filter(l -> l.contains(finalProp)).findFirst();
    return targetLine.map(l -> {
      int index = l.indexOf(finalProp);
      if (index > 0) {
        l = l.substring(index);
      }
      return l.replace(finalProp, "").trim();
    });
  }

  private static String getPropertyValueFromTemplate(String resourceTemplate, String property) {
    return getOptionalPropertyValueFromTemplate(resourceTemplate, property)
        .orElseThrow(() -> new IllegalArgumentException(
            "Template does not contain property. " + resourceTemplate));
  }

  public static GroupVersionKind getGVKFromTemplate(String resourceTemplate) {
    String apiVersion = getApiVersionFromTemplate(resourceTemplate);
    String kind = getKindFromTemplate(resourceTemplate);
    return new GroupVersionKind(apiVersion, kind);
  }

}
