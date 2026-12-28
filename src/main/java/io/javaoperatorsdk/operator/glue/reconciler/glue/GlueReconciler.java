package io.javaoperatorsdk.operator.glue.reconciler.glue;

import java.util.*;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.base.PatchContext;
import io.fabric8.kubernetes.client.dsl.base.PatchType;
import io.fabric8.kubernetes.client.utils.Serialization;
import io.javaoperatorsdk.operator.api.reconciler.*;
import io.javaoperatorsdk.operator.glue.GlueException;
import io.javaoperatorsdk.operator.glue.Utils;
import io.javaoperatorsdk.operator.glue.conditions.JavaScripCondition;
import io.javaoperatorsdk.operator.glue.conditions.ReadyCondition;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.GlueStatus;
import io.javaoperatorsdk.operator.glue.customresource.glue.condition.ConditionSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.condition.JavaScriptConditionSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.condition.ReadyConditionSpec;
import io.javaoperatorsdk.operator.glue.dependent.GCGenericBulkDependentResource;
import io.javaoperatorsdk.operator.glue.dependent.GCGenericDependentResource;
import io.javaoperatorsdk.operator.glue.dependent.GenericBulkDependentResource;
import io.javaoperatorsdk.operator.glue.dependent.GenericDependentResource;
import io.javaoperatorsdk.operator.glue.reconciler.ValidationAndStatusHandler;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;
import io.javaoperatorsdk.operator.glue.templating.GenericTemplateHandler;
import io.javaoperatorsdk.operator.processing.GroupVersionKind;
import io.javaoperatorsdk.operator.processing.dependent.workflow.Condition;
import io.javaoperatorsdk.operator.processing.dependent.workflow.KubernetesResourceDeletedCondition;
import io.javaoperatorsdk.operator.processing.dependent.workflow.WorkflowBuilder;

import static io.javaoperatorsdk.operator.glue.Utils.getResourceForSSAFrom;
import static io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler.FOR_GLUE_OPERATOR_LABEL_VALUE;
import static io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler.PARENT_RELATED_RESOURCE_NAME;

@ControllerConfiguration(name = GlueReconciler.GLUE_RECONCILER_NAME)
public class GlueReconciler implements Reconciler<Glue>, Cleaner<Glue> {

  private static final Logger log = LoggerFactory.getLogger(GlueReconciler.class);
  public static final String DEPENDENT_NAME_ANNOTATION_KEY =
      "io.javaoperatorsdk.operator.glue/resource-name";
  public static final String PARENT_GLUE_FINALIZER_PREFIX =
      "io.javaoperatorsdk.operator.glue/";
  public static final String GLUE_RECONCILER_NAME = "glue";


  private final ValidationAndStatusHandler validationAndStatusHandler;
  private final InformerRegister informerRegister;

  private final KubernetesResourceDeletedCondition deletePostCondition =
      new KubernetesResourceDeletedCondition();

  private final GenericTemplateHandler genericTemplateHandler;

  public GlueReconciler(ValidationAndStatusHandler validationAndStatusHandler,
      InformerRegister informerRegister,
      GenericTemplateHandler genericTemplateHandler) {
    this.validationAndStatusHandler = validationAndStatusHandler;
    this.informerRegister = informerRegister;
    this.genericTemplateHandler = genericTemplateHandler;
  }

  /**
   * Handling finalizers for GlueOperator: Glue ids a finalizer to parent, that is necessary since
   * on clean up the resource name might be calculated based on the parents name, and it this way
   * makes sure that parent is not cleaned up until the Glue is cleaned up. The finalizer is removed
   * during cleanup. On Glue side however it is important to make sure that if the parent is deleted
   * glue gets deleted too, this is made sure in the reconcile method for glue explicitly deleting
   * itself.
   */

  @Override
  public UpdateControl<Glue> reconcile(Glue primary,
      Context<Glue> context) {

    log.debug("Reconciling glue. name: {} namespace: {}",
        primary.getMetadata().getName(), primary.getMetadata().getNamespace());

    validationAndStatusHandler.checkIfValidGlueSpec(primary.getSpec());

    registerRelatedResourceInformers(context, primary);
    if (deletedGlueIfParentMarkedForDeletion(context, primary)) {
      return UpdateControl.noUpdate();
    }
    addFinalizersToParentResource(primary, context);
    var actualWorkflow = buildWorkflowAndRegisterInformers(primary, context);
    var result = actualWorkflow.reconcile(primary, context);
    cleanupRemovedResourcesFromWorkflow(context, primary);
    informerRegister.deRegisterInformerOnResourceFlowChange(context, primary);
    result.throwAggregateExceptionIfErrorsPresent();
    patchRelatedResourcesStatus(context, primary);
    return validationAndStatusHandler.handleStatusUpdate(primary);
  }

  @Override
  public DeleteControl cleanup(Glue primary, Context<Glue> context) {

    log.debug("Cleanup for Glue. Name: {} namespace: {}", primary.getMetadata().getName(),
        primary.getMetadata().getNamespace());

    registerRelatedResourceInformers(context, primary);
    if (isGlueOfAGlueOperator(primary)
        && getParentRelatedResource(primary, context).isEmpty()) {
      if (parentExistsOnServer(primary, context)) {
        // removing the Glue finalizer now would leave the finalizer of the Glue on the parent
        throw new GlueException("Parent resource of Glue not in the cache. Glue name: "
            + primary.getMetadata().getName() + " namespace: "
            + primary.getMetadata().getNamespace());
      }
      return cleanupWithoutParent(primary, context);
    }
    var actualWorkflow = buildWorkflowAndRegisterInformers(primary, context);
    var result = actualWorkflow.cleanup(primary, context);
    result.throwAggregateExceptionIfErrorsPresent();

    var deletableResourceCount = actualWorkflow.getDependentResourcesByName()
        .entrySet().stream().filter(e -> e.getValue().isDeletable()).count();

    // add this logic to josdk with deleted dependents
    if (!result.allPostConditionsMet() || result.getDeleteCalledOnDependents()
        .size() < deletableResourceCount) {
      return DeleteControl.noFinalizerRemoval();
    } else {
      removeFinalizerForParent(primary, context);
      actualWorkflow.getDependentResourcesWithoutActivationCondition().forEach(dr -> {
        var genericDependentResource = (GenericDependentResource) dr;
        informerRegister.deRegisterInformer(
            genericDependentResource.getGroupVersionKind(),
            primary, context);
      });
      informerRegister.deRegisterInformerForRelatedResources(primary, context);

      return DeleteControl.defaultDelete();
    }
  }

  /**
   * The names of the child resources might be templated from the parent, so without it the workflow
   * cannot be built. The children are deleted based on their owner reference or annotations
   * instead.
   */
  private DeleteControl cleanupWithoutParent(Glue primary, Context<Glue> context) {
    log.debug("Parent is gone, deleting children without workflow. Glue name: {} namespace: {}",
        primary.getMetadata().getName(), primary.getMetadata().getNamespace());
    var gvks = primary.getSpec().getChildResources().stream().map(Utils::getGVK)
        .collect(Collectors.toSet());
    gvks.forEach(gvk -> informerRegister.registerInformer(context, gvk, primary));
    var children = context.getSecondaryResources(GenericKubernetesResource.class).stream()
        .filter(r -> r.getMetadata().getAnnotations().containsKey(DEPENDENT_NAME_ANNOTATION_KEY)
            && Utils.isChildResourceOf(r, primary))
        .toList();
    if (!children.isEmpty()) {
      children.forEach(r -> context.getClient().resource(r).delete());
      // reconciled again on the delete events
      return DeleteControl.noFinalizerRemoval();
    }
    gvks.forEach(gvk -> informerRegister.deRegisterInformer(gvk, primary, context));
    informerRegister.deRegisterInformerForRelatedResources(primary, context);
    return DeleteControl.defaultDelete();
  }

  private boolean parentExistsOnServer(Glue primary, Context<Glue> context) {
    return primary.getSpec().getRelatedResources().stream()
        .filter(r -> r.getName().equals(PARENT_RELATED_RESOURCE_NAME))
        .findAny()
        .map(r -> {
          var resources =
              context.getClient().genericKubernetesResources(r.getApiVersion(), r.getKind());
          var namespace = Utils.relatedResourceNamespace(primary, r);
          var name = r.getResourceNames().get(0);
          var parent = namespace == null ? resources.withName(name).get()
              : resources.inNamespace(namespace).withName(name).get();
          return parent != null;
        })
        .orElse(false);
  }

  @Override
  public ErrorStatusUpdateControl<Glue> updateErrorStatus(Glue resource, Context<Glue> context,
      Exception e) {
    if (resource.getStatus() == null) {
      resource.setStatus(new GlueStatus());
    }
    return validationAndStatusHandler.updateStatusErrorMessage(e, resource);
  }

  private boolean deletedGlueIfParentMarkedForDeletion(Context<Glue> context, Glue primary) {
    var parent = getParentRelatedResource(primary, context);
    if (parent.map(HasMetadata::isMarkedForDeletion).orElse(false)) {
      context.getClient().resource(primary).delete();
      return true;
    } else {
      return false;
    }
  }

  private void registerRelatedResourceInformers(Context<Glue> context,
      Glue glue) {
    glue.getSpec().getRelatedResources()
        .forEach(r -> informerRegister.registerInformerForRelatedResource(context, glue, r));
  }

  // todo test
  void cleanupRemovedResourcesFromWorkflow(Context<Glue> context,
      Glue primary) {
    context.getSecondaryResources(GenericKubernetesResource.class).forEach(r -> {
      String dependentName = r.getMetadata().getAnnotations().get(DEPENDENT_NAME_ANNOTATION_KEY);
      // related resources are secondary resources too, they might be children of another Glue
      if (dependentName != null && Utils.isChildResourceOf(r, primary)
          && primary.getSpec().getChildResources().stream()
              .filter(pr -> pr.getName().equals(dependentName)).findAny().isEmpty()) {
        try {
          log.debug("Deleting resource with name: {}", dependentName + "for resource flow: {} "
              + primary.getMetadata().getName());
          context.getClient().resource(r).delete();
        } catch (KubernetesClientException e) {
          // can happen that already deleted, just in cache.
          log.warn("Error during deleting resource on workflow change", e);
        }
      }
    });
  }

  io.javaoperatorsdk.operator.processing.dependent.workflow.Workflow<Glue> buildWorkflowAndRegisterInformers(
      Glue primary, Context<Glue> context) {
    var builder = new WorkflowBuilder<Glue>();

    // dependents are added first, so dependsOn can reference resources declared later
    Map<String, GenericDependentResource> dependentResources = new HashMap<>();
    Map<String, WorkflowBuilder<Glue>.WorkflowNodeConfigurationBuilder> nodeBuilders =
        new HashMap<>();
    primary.getSpec().getChildResources().forEach(spec -> {
      var dr = createDependentAndRegisterInformer(primary, context, spec);
      dependentResources.put(spec.getName(), dr);
      nodeBuilders.put(spec.getName(), builder.addDependentResourceAndConfigure(dr));
    });
    // unknown names and cycles are reported by the validation on reconcile, cleanup should still
    // work
    var dependsOn = Utils.acyclicDependsOn(primary.getSpec().getChildResources(),
        cycle -> log.debug("Ignoring dependsOn cycle: {} of Glue: {}", cycle,
            primary.getMetadata().getName()));
    primary.getSpec().getChildResources().forEach(spec -> configureNode(spec,
        dependsOn.get(spec.getName()), nodeBuilders.get(spec.getName()), dependentResources));

    return builder.build();
  }

  private GenericDependentResource createDependentAndRegisterInformer(Glue primary,
      Context<Glue> context, DependentResourceSpec spec) {

    // todo test processing ns not as template
    // todo test processing ns as template
    // name can reference related resources todo doc
    var bulk = Boolean.TRUE.equals(spec.getBulk());
    var glueNamespace = primary.getMetadata().getNamespace().trim();
    Optional<String> targetNamespace;
    boolean resourceInSameNamespaceAsPrimary;
    if (bulk) {
      // can be templated per item (like inside {#for}), so it cannot be rendered on its own; the
      // items are garbage collected only if it is literally the namespace of the Glue
      targetNamespace = Optional.empty();
      resourceInSameNamespaceAsPrimary =
          Utils.getNamespace(spec).map(n -> n.trim().equals(glueNamespace)).orElse(true);
    } else {
      targetNamespace = Utils.getNamespace(spec).map(ns -> genericTemplateHandler
          .processTemplate(ns, primary, false, context));
      resourceInSameNamespaceAsPrimary =
          targetNamespace.map(n -> n.trim().equals(glueNamespace)).orElse(true);
    }
    String name = null;
    if (!bulk) {
      name = genericTemplateHandler.processTemplate(Utils.getName(spec), primary, false, context);
    }
    var dr = createDependentResource(name, spec, resourceInSameNamespaceAsPrimary,
        targetNamespace.orElse(null));
    GroupVersionKind gvk = dr.getGroupVersionKind();
    var es = informerRegister.registerInformer(context, gvk, primary);
    dr.setEventSource(es);
    return dr;
  }

  private void configureNode(DependentResourceSpec spec, List<String> dependsOn,
      WorkflowBuilder<Glue>.WorkflowNodeConfigurationBuilder nodeBuilder,
      Map<String, GenericDependentResource> dependentResources) {
    dependsOn.forEach(d -> nodeBuilder.dependsOn(dependentResources.get(d)));
    // if resources do not depend on another, there is no reason to add cleanup condition
    if (!spec.getDependsOn().isEmpty()) {
      var dr = dependentResources.get(spec.getName());
      nodeBuilder.withDeletePostcondition(dr instanceof GenericBulkDependentResource bulk
          ? bulkResourcesDeletedCondition(bulk)
          : deletePostCondition);
    }

    Optional.ofNullable(spec.getReadyPostCondition())
        .ifPresent(c -> nodeBuilder.withReadyPostcondition(toCondition(c)));
    Optional.ofNullable(spec.getCondition())
        .ifPresent(c -> nodeBuilder.withReconcilePrecondition(toCondition(c)));
  }

  // KubernetesResourceDeletedCondition looks up a single resource, which a bulk resource has not
  private static Condition<GenericKubernetesResource, Glue> bulkResourcesDeletedCondition(
      GenericBulkDependentResource bulk) {
    return (dependentResource, primary, context) -> bulk.getSecondaryResources(primary, context)
        .isEmpty();
  }

  private GenericDependentResource createDependentResource(String resourceName,
      DependentResourceSpec spec, Boolean resourceInSameNamespaceAsPrimary, String namespace) {

    if (spec.getDependsOn().isEmpty() &&
        resourceInSameNamespaceAsPrimary && !spec.isClusterScoped()) {
      return spec.getResourceTemplate() != null
          ? spec.getBulk()
              ? new GCGenericBulkDependentResource(genericTemplateHandler,
                  spec.getResourceTemplate(),
                  spec.getName(),
                  spec.isClusterScoped(), spec.getMatcher())
              : new GCGenericDependentResource(genericTemplateHandler, spec.getResourceTemplate(),
                  spec.getName(), resourceName, namespace,
                  spec.isClusterScoped(), spec.getMatcher())
          : new GCGenericDependentResource(genericTemplateHandler, spec.getResource(),
              spec.getName(), resourceName, namespace,
              spec.isClusterScoped(), spec.getMatcher());
    } else {
      return spec.getResourceTemplate() != null
          ? Boolean.TRUE.equals(spec.getBulk())
              ? new GenericBulkDependentResource(genericTemplateHandler,
                  spec.getResourceTemplate(), spec.getName(), spec.isClusterScoped(),
                  spec.getMatcher())
              : new GenericDependentResource(genericTemplateHandler,
                  spec.getResourceTemplate(), spec.getName(), resourceName, namespace,
                  spec.isClusterScoped(),
                  spec.getMatcher())
          : new GenericDependentResource(genericTemplateHandler,
              spec.getResource(), spec.getName(), resourceName, namespace, spec.isClusterScoped(),
              spec.getMatcher());
    }
  }

  private void patchRelatedResourcesStatus(Context<Glue> context,
      Glue primary) {

    var targetRelatedResources = primary.getSpec().getRelatedResources().stream()
        .filter(r -> r.getStatusPatch() != null || r.getStatusPatchTemplate() != null)
        .toList();

    if (targetRelatedResources.isEmpty()) {
      return;
    }
    var actualData = genericTemplateHandler.createDataWithResources(primary, context);

    targetRelatedResources.forEach(r -> {
      var relatedResources = Utils.getRelatedResources(primary, r, context);

      var objectTemplate = r.getStatusPatch() != null;
      var template =
          objectTemplate ? Serialization.asYaml(r.getStatusPatch()) : r.getStatusPatchTemplate();
      var resultTemplate =
          genericTemplateHandler.processTemplate(actualData, template, objectTemplate);
      var statusObjectMap = GenericTemplateHandler.parseTemplateToMapObject(resultTemplate);
      relatedResources.forEach((n, kr) -> {
        if (kr != null) {
          kr.setAdditionalProperty("status", statusObjectMap);
          context.getClient().resource(kr).patchStatus();
        }
      });
    });

  }

  @SuppressWarnings({"rawtypes"})
  private Condition toCondition(ConditionSpec condition) {
    if (condition instanceof ReadyConditionSpec readyConditionSpec) {
      return new ReadyCondition(readyConditionSpec.isNegated());
    } else if (condition instanceof JavaScriptConditionSpec jsCondition) {
      return new JavaScripCondition(jsCondition.getScript());
    }
    throw new IllegalStateException("Unknown condition: " + condition);
  }

  private void addFinalizersToParentResource(Glue primary, Context<Glue> context) {
    if (!isGlueOfAGlueOperator(primary)) {
      return;
    }
    var parent = getParentRelatedResource(primary, context);

    parent.ifPresent(p -> {
      log.debug("Adding finalizer to parent. Glue name: {} namespace: {}",
          primary.getMetadata().getName(), primary.getMetadata().getNamespace());
      String finalizer = parentFinalizer(primary.getMetadata().getName());
      if (!p.getMetadata().getFinalizers().contains(finalizer)) {
        var res = getResourceForSSAFrom(p);
        res.getMetadata().getFinalizers().add(finalizer);
        patchResource(res, context);
      }
    });
  }

  private void removeFinalizerForParent(Glue primary, Context<Glue> context) {
    if (!isGlueOfAGlueOperator(primary)) {
      return;
    }
    var parent = getParentRelatedResource(primary, context);
    parent.ifPresentOrElse(p -> {
      log.debug("Removing finalizer from parent. Glue name: {} namespace: {}",
          primary.getMetadata().getName(), primary.getMetadata().getNamespace());
      String finalizer = parentFinalizer(primary.getMetadata().getName());
      if (p.getMetadata().getFinalizers().contains(finalizer)) {
        var res = getResourceForSSAFrom(p);
        patchResource(res, context);
      }
    }, () -> log.warn(
        "Parent resource expected to be present on cleanup. Glue name: {} namespace: {}",
        primary.getMetadata().getName(), primary.getMetadata().getNamespace()));
  }

  private GenericKubernetesResource patchResource(GenericKubernetesResource res,
      Context<Glue> context) {
    return context.getClient().resource(res)
        .patch(new PatchContext.Builder()
            .withFieldManager(context.getControllerConfiguration().fieldManager())
            .withForce(true)
            .withPatchType(PatchType.SERVER_SIDE_APPLY)
            .build());
  }

  Optional<GenericKubernetesResource> getParentRelatedResource(Glue primary,
      Context<Glue> context) {
    var parentRelated = primary.getSpec().getRelatedResources().stream()
        .filter(r -> r.getName().equals(PARENT_RELATED_RESOURCE_NAME))
        .findAny();

    return parentRelated.flatMap(r -> {
      var relatedResources = Utils.getRelatedResources(primary, r, context);
      if (relatedResources.size() > 1) {
        throw new IllegalStateException(
            "parent related resource contains more resourceNames for glue name: "
                + primary.getMetadata().getName()
                + " namespace: " + primary.getMetadata().getNamespace());
      }
      if (relatedResources.isEmpty()) {
        return Optional.empty();
      } else {
        // the value is null if the parent is not in the cache (anymore)
        return Optional.ofNullable(relatedResources.entrySet().iterator().next().getValue());
      }
    });
  }

  private String parentFinalizer(String glueName) {
    return PARENT_GLUE_FINALIZER_PREFIX + glueName;
  }

  public static boolean isGlueOfAGlueOperator(Glue glue) {
    var labelValue =
        glue.getMetadata().getLabels().get(GlueOperatorReconciler.FOR_GLUE_OPERATOR_LABEL_KEY);
    return FOR_GLUE_OPERATOR_LABEL_VALUE.equals(labelValue);

  }

}
