# Reference Documentation

The implementation generalizes and extends [`DependentResource`](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/dependent-resources/) 
and [`Workflow`](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/workflows/) features 
of [Java Operator SDK](https://github.com/operator-framework/java-operator-sdk) and more.
Although it is limited only to Kubernetes resources it makes it very easy to use in language-independent 
(DependentResources in JOSDK are also covering external resources) way. 

This page describes the `Glue` and `GlueOperator` resources. See also:

- [Templating](templating.md) - how to write the templates used in these resources
- [Operations](operations.md) - deployment, access rights, configuration, troubleshooting and migration
- [Samples](sample-index.md)

## [Glue resource](https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glues.io.javaoperatorsdk.operator.glue-v1.yml)

`Glue` is the heart of the operator. Note that `GlueOperator` controller just creates a new `Glue` with a related resource, 
for each parent custom resource. `Glue` defines `childResources` (sometimes referred to as managed resources) and `related resources`:

### Child resources

#### Attributes

The `childResources` section is a list of resources to be reconciled (created, updated, deleted by controller). 
It has several attributes:

| Attribute            | Type                              | Required                                     | Default |
|----------------------|-----------------------------------|----------------------------------------------|---------|
| `name`               | string                            | yes                                          |         |
| `clusterScoped`      | boolean                           | for cluster scoped resources                 | `false` |
| `resource`           | object                            | either this or `resourceTemplate`            |         |
| `resourceTemplate`   | string                            | either this or `resource`, always for `bulk` |         |
| `dependsOn`          | list of names                     | no                                           |         |
| `condition`          | [condition](#built-in-conditions) | no                                           |         |
| `readyPostCondition` | [condition](#built-in-conditions) | no                                           |         |
| `matcher`            | `SSA` or `NONE`                   | no                                           | `SSA`   |
| `bulk`               | boolean                           | no                                           | `false` |

- **`name`** - is a mandatory unique (unique also regarding related resources) attribute.
  The resource is referenced by this name from other places, typically other resource templates and `JSCondition`.
  If it is used in a `JSCondition` the `name` must be a valid JavaScript variable name.
- **`clusterScoped`** - a flag to indicate if the resource is cluster scoped. Default value is `false`. 
  It is mandatory to set this for cluster scoped resources.
- **`resource`** - is the desired state of the resource, see [how it is applied](#applying-child-resources). The resource is templated using
  [qute templating engine](https://quarkus.io/guides/qute-reference), other resources can be referenced from the templates, see below.  
  If the resource is namespace scoped and the namespace attribute is not specified in `.metadata` automatically the namespace of `Glue` 
  is used.
- **`resourceTemplate`** - a string template for the resource that allows the use of all features of Qute. See sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/SimpleBulk.yaml).  
- **`dependsOn`** - is a list of names of other child resources (not related resources). The resource is not reconciled until all the resources
   which it depends on are not reconciled and ready (if there is a `readyPostCondition` present). 
   Note that during the cleanup phase (when a `Glue` is deleted) resources are cleaned up in reverse order.
- **`condition`** - a condition to specify if the resource should be there or not, thus even if the condition is evaluated to be `true`
   and the resource is created, if one of the following reconciliations the condition is evaluated to `false` the resource is deleted.
   (Same as `reconcilePrecondition` in Java Operator SDK)
- **`readyPostCondition`** - condition to check if the resource is considered to be ready. If a resource is ready all the resources, which depend on it
   can proceed in reconciliation.
- **`matcher`** - by default (value `SSA`) the actual resource is compared with the desired one, see [details](#applying-child-resources).
  This makes the reconciliation much more efficient, since the controller updates the resource only if it truly changed. However,
  it is not always possible to match resources because of some characteristics of Kubernetes API (default values, value conversions, etc)
  so you can always opt out the matching (use value `NONE`), and update the resource on every reconciliation.
- **`bulk`** - a flag to indicate if the child resource is a bulk resource (see below), default is `false`.

#### Built-in conditions

At the moment there are two types of built-in conditions provided:

- **`ReadyCondition`** - check if a resource is up and running. Use it only as a `readyPostCondition`. See sample usage [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/sample/mutation/mutation.glue.yaml#L24-L25).
- **`JSCondition`** - a generic condition, that allows writing conditions in JavaScript. As input, all the resources are available which
  are either child or related. The script should return a boolean value.
  See accessing the related resource in [WebPage sample](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/sample/webpage/webpage.operator.yaml#L62-L64),
  and cross-referencing resources [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/TwoResourcesAndCondition.yaml#L23-L28).

Some details to consider when using conditions:

- `ReadyCondition` has an optional `negated` attribute (default is `false`). If it is `true`, the condition is met
  as long as the resource is **not** ready.
- The result of a `JSCondition` is the value of the last expression of the script. Do not use a `return` statement.
- The actual state of the resource, for which the `JSCondition` is defined, can be accessed as `target`.
- In a script child resources (and `target`) are defined only if the resource already exists, check it with `typeof configMap1 !== "undefined"`
  if that is not guaranteed by `dependsOn`. A related resource that does not exist is `null`.
- `glueMetadata` is not available in scripts, only in templates.

#### Applying child resources

By default, child resources are **not** applied using Server Side Apply (SSA). A resource is created if it does not exist, and updated
(with an HTTP `PUT` request) if it does not match the desired state.
An already existing resource, that was not created by the `Glue`, is not taken over, the reconciliation fails in that case.

A resource matches if all the values from the desired state are present in the actual one. Additional values in the actual resource
are ignored, since those might be defaults, or set by other controllers. This also means that if a value is only
removed from the template, that alone does not trigger an update of the resource. Set `matcher` to `NONE` to update the resource on every reconciliation.
`NONE` has no effect on `Deployments` (`apps/v1`), those are always matched.

To create, update and match child resources using SSA, set the `glue.dependent-resources.ssa-based-create-update-match` property to `true`,
see [configuration](operations.md#passing-configuration-values). This applies to all the resources managed by the operator.

#### Bulk Resources

Bulk is a type of child resource that handles a dynamic number of resources. For example, if you want to create many ConfigMaps based on some value in your custom resource.
To use bulk resources set `bulk` flag of `childResource` to `true`. For now, **only** `resourceTemplate` is allowed in bulk resources, where you specify a yaml that contains 
a list of resources under `items` key. As for non-bulk resources, all the related resources, parent and other child resources which this resource `dependsOn`, are available in the template.
Naturally, only one kind of resource is allowed in the generated resource list.

In the following sample, the number of created `ConfigMaps` is based on the `replicas` value from the `.spec` of the custom resource:

```yaml
apiVersion: io.javaoperatorsdk.operator.glue/v1beta1
kind: GlueOperator
metadata:
  name: bulk-sample
spec:
  parent:
    apiVersion: io.javaoperatorsdk.operator.glue/v1
    kind: TestCustomResource
  childResources:
    - name: configMaps
      bulk: true             # set bulk flag to true
      resourceTemplate: |    # only resourceTemplate allowed
        items:               # items wraps the templated resources
        {#for i in parent.spec.replicas}  # using parent's spec to template all the resources
        - apiVersion: v1
          kind: ConfigMap
          metadata:
            name: {parent.metadata.name}-{i}  # unique name is generated for all resources
          data:
            key: "value{i}"
        {/for}
```

See the `GlueOperator` example [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glueoperator/BulkOperator.yaml) and a simple `Glue` example [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/SimpleBulk.yaml#L9).

Note that at the moment there are [limitations](#known-limitations) on using bulk resources with `dependsOn` and `clusterScoped`.

### Related resources

Related resources are resources that are not reconciled (not created, updated, or deleted) during reconciliation, but serve as an input for it.
See sample usage within `Glue` [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/RelatedResourceSimpleWithCondition.yaml)
The following attributes can be defined for a related resource:

| Attribute             | Type           | Required                     | Default                 |
|-----------------------|----------------|------------------------------|-------------------------|
| `name`                | string         | yes                          |                         |
| `clusterScoped`       | boolean        | for cluster scoped resources | `false`                 |
| `apiVersion`          | string         | yes                          |                         |
| `kind`                | string         | yes                          |                         |
| `namespace`           | string         | no                           | namespace of the `Glue` |
| `resourceNames`       | list of string | yes                          |                         |
| `statusPatch`         | object         | no                           |                         |
| `statusPatchTemplate` | string         | no                           |                         |

- **`name`** - same as for child resource, unique identifier, used to reference the resource.
- **`clusterScoped`** - if the related resource is cluster scoped. Default is `false`.
- **`apiVersion`** - Kubernetes resource API Version of the resource
- **`kind`** - Kubernetes kind property of the resource
- **`namespace`** - namespace of the related resources. Default is the namespace of the `Glue`. See [sample](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/RelatedResourceFromDifferentNamespace.yaml#L19).
- **`resourceNames`** - list of the names of the resources, all of them in the same `namespace`.
- **`statusPatch`** - template object used to update status of the related resource at the end of the reconciliation. See [sample](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/PatchRelatedStatus.yaml#L20-L21).
    All the available resources (child, related) are provided.         
- **`statusPatchTemplate`** - same as `statusPatch` just as a string template. See [sample](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/PatchRelatedStatusWithTemplate.yaml#L20-L21).

### Referencing other resources

Both in `JSCondition` and resource templates other resources can be referenced by the name. 

If there are more `resourceNames` specified for a related resource, the resource is referenced in a form
`[related resource name]#[resource name]`. See sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/MultiNameRelatedResource.yaml).

When a resource `B` references another resource `A`, resource `A` will be guaranteed to be in the cache - especially for initial reconciliation when the resource is created -
only if `B` depends on `A` on it. This is natural, in other words, after reconciliation up-to-date version of the resource is guaranteed to be in the cache after reconciliation.
See sample resource cross-referencing [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/CrossReferenceResource.yaml).

The metadata of `Glue` can be referenced under `glueMetadata`, see sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/TemplateForConcurrency.yaml#L12-L12)

In addition to that in `GlueOperator` the **`parent`** attribute can be used to reference the parent resource on which behalf the resources are created. See sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glueoperator/SimpleGlueOperator.yaml).

### Reconciliation notes

The reconciliation is triggered either on a change of the `Glue` or any child or related resources. 

On every reconciliation, each child resource is reconciled, and if a resource is updated, it is added to a cache, so it is available for templating
for a resource that depends on it.

The `DependentResource` implementation of JOSDK makes all kinds of optimizations on the reconciliation which are utilized (or will be also here). 

### Status

Both `Glue` and `GlueOperator` have the following attributes in the `.status`:

- **`observedGeneration`** - the `.metadata.generation` of the resource that was last reconciled successfully.
- **`errorMessage`** - the reason if the last reconciliation failed, for example because of a non-unique name or an error in a template.
  It is removed after a successful reconciliation. Long messages are truncated, see the log of the operator for the details.

This is the first place to check if resources are not created as expected. The short name of `Glue` is `g`, and `go` of `GlueOperator`:

```bash
kubectl get g my-glue -o jsonpath='{.status.errorMessage}'
kubectl get go my-operator -o jsonpath='{.status.errorMessage}'
```

## [GlueOperator resource](https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glueoperators.io.javaoperatorsdk.operator.glue-v1.yml)

The specs of `GlueOperator` are almost identical to `Glue`, it just adds some additional attributes: 

| Attribute                | Type    | Required                   | Default                 |
|--------------------------|---------|----------------------------|-------------------------|
| `parent.apiVersion`      | string  | yes                        |                         |
| `parent.kind`            | string  | yes                        |                         |
| `parent.labelSelector`   | string  | no                         |                         |
| `parent.clusterScoped`   | boolean | for cluster scoped parents | `false`                 |
| `parent.status`          | object  | no                         |                         |
| `parent.statusTemplate`  | string  | no                         |                         |
| `glueMetadata.name`      | string  | for cluster scoped parents | `<parent name>-<kind>`  |
| `glueMetadata.namespace` | string  | for cluster scoped parents | namespace of the parent |

 - **`parent`** - specifies the resources handled by the operator. Targets are usually custom resources but not necessarily,
     it also works with built-in Kubernetes resources. With the following sub-attributes:
   - **`apiVersion`** and **`kind`** - of the target custom resources.
   - **`labelSelector`** - optional label selector for the target resources.
   - **`clusterScoped`** - optional boolean value, if the parent resource is cluster scoped. Default is `false`.
   - **`status`** - template object to update status of the parent resource at the end of the reconciliation.
     All the resources (parent, child, related) are available.
   - **`statusTemplate`** - same as `status` just as a string template.
 - **`glueMetadata`** - optionally, you can customize the `Glue` resource created for each parent resource. 
    This is especially important when the parent is a cluster scoped resource - in that case it is mandatory to set. 
    Using this you can specify the **`name`** and **`namespace`** of the created `Glue`. If `glueMetadata` is present, both of them must be set.
    Both are string templates, where only the `parent` is available.
    See usage on the sample [secret-copy-operator](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/sample/secretcopy/secret-copy.operator.yaml#L10-L12). 

Some aspects to consider:

 - Only one `GlueOperator` is supported for a parent resource type (`apiVersion` and `kind`) within a deployment of the operator.
 - If a `GlueOperator` is deleted, the `Glue` resources already created by it are **not** deleted, thus those (and their child resources) are still reconciled.
   A `Glue` is deleted when its parent resource is deleted.

See minimal `GlueOperator` [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glueoperator/SimpleGlueOperator.yaml).

## Known limitations

Limitations marked with [#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227) will be removed by that pull request.

- **Bulk resources** cannot be used with `dependsOn`, with `clusterScoped`, or in a namespace other than the namespace of the `Glue`.
  Also `matcher: NONE` has no effect on them. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
- **`dependsOn`** can only reference child resources that are listed before the actual one in `childResources`. Otherwise the reconciliation fails,
  and the `Glue` cannot be deleted either until the order is corrected. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
- **Names in `JSCondition`**: if there is a `JSCondition` in a `Glue`, the `name` of **all** the child and related resources must be a valid JavaScript
  variable name, even if the script does not use them. For example with a related resource called `my-secret` all the `JSConditions` of the `Glue` fail.
  For the same reason `JSCondition` cannot be used together with related resources that have more than one `resourceNames`. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
- **Name and namespace in `resourceTemplate`** are read from the first line that contains `name:` and `namespace:`.
  Make sure that `metadata.name` and `metadata.namespace` precede other similar lines, like the label `app.kubernetes.io/name: my-app`. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
- **Values are not escaped** when they are inserted into a template. If a value contains a double quote (`"`), the resulting YAML might be invalid,
  and line breaks are replaced by spaces if the placeholder is in double quotes, which is always the case for object templates.
  This also applies to the `html` attribute in the WebPage sample. For a `ConfigMap` this can be avoided by using `binaryData` with an encoded value:

  ```yaml
  binaryData:
    index.html: "{parent.spec.html.encodeBase64}"
  ```
- **Attributes named `size`, `keys`, `keySet`, `values`, `entrySet`, `empty` or `isEmpty`** cannot be referenced in templates with the dot notation, since Qute
  resolves those as properties of the enclosing object. For example `{parent.spec.size}` is the number of the attributes in the `spec`.
  Use `{parent.spec.get('size')}` instead.

## Deployment

How to deploy and configure the operator is described on the [operations](operations.md) page, including:

- [Access rights](operations.md#access-rights)
- [Passing configuration values](operations.md#passing-configuration-values)
- [Sharding with label selectors](operations.md#sharding-with-label-selectors)
- [Troubleshooting](operations.md#troubleshooting)
- [Migrating from the Quarkus based versions](operations.md#migrating-from-the-quarkus-based-versions)

## Related documents

- [Dependent Resources documentation in Java Operator SDK](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/dependent-resources/)
- [Workflows documentation in Java Operator SDK](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/workflows/)
