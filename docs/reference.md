# Reference Documentation

The implementation generalizes and extends [`DependentResource`](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/dependent-resources/) 
and [`Workflow`](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/workflows/) features 
of [Java Operator SDK](https://github.com/operator-framework/java-operator-sdk) and more.
Although it is limited only to Kubernetes resources it makes it very easy to use in language-independent 
(DependentResources in JOSDK are also covering external resources) way. 

## Generic Notes

 - All templates (both object and string-based) uses [Qute templating engine](https://quarkus.io/guides/qute-reference). While objects allow only
   placeholders, in string templates you can also use the sections of Qute, like `{#for}` and `{#if}`.
   Note that Qute is used as a standalone library. Features that are provided by its Quarkus integration, for example the `str:`, `config:`
   and `time:` namespaces, are not available.
        
   ONLY for object-based templates (thus not string templates) the values can be set using the placeholder notation from Qute: 
   ```yaml
   value: "{string.value}" 
   ```
   With this standard notation, the result value will be always encoded in double quotes:
    ```yaml
   value: "1" 
   ```
   Since there is no simple way to check if the referenced value is a string or other value
   (boolean, numeric, etc) for non-string values, user should use double brackets:
    ```yaml
   value: "{{nonstring.value}}" 
   ```
   what would result in a value without enclosed double quotes in the produced yaml:
    ```yaml
   value: 1 
   ```
   See sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/sample/webpage/webpage.operator.yaml#L10).
   Implementation wise, this is a preprocessor that strips the enclosed quotes and additional curly bracket
   before it is passed to Qute.
   In the future, we might remove such obligation by checking the type 
   of the target value in the related schema.

## [Glue resource](https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glues.io.javaoperatorsdk.operator.glue-v1.yml)

`Glue` is the heart of the operator. Note that `GlueOperator` controller just creates a new `Glue` with a related resource, 
for each parent custom resource. `Glue` defines `childResources` (sometimes referred to as managed resources) and `related resources`:

### Child resources

#### Attributes

The `childResources` section is a list of resources to be reconciled (created, updated, deleted by controller). 
It has several attributes:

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

A resource matches if all the values from the desired state are present in the actual one. Additional values in the actual resource
are ignored, since those might be defaults, or set by other controllers. This also means that if a value is only
removed from the template, that alone does not trigger an update of the resource. Set `matcher` to `NONE` to update the resource on every reconciliation.
`NONE` has no effect on `Deployments` (`apps/v1`), those are always matched.

To create, update and match child resources using SSA, set the `glue.dependent-resources.ssa-based-create-update-match` property to `true`,
see [configuration](#passing-configuration-values). This applies to all the resources managed by the operator.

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

## Deployment

Implementation is using [Java Operator SDK](https://github.com/operator-framework/java-operator-sdk), 
see the supported [configuration options](#passing-configuration-values) below.

With every release, there are Kubernetes resources provided to make an initial deployment very simple.
See `kubernetes.yml` in [release assets](https://github.com/java-operator-sdk/kubernetes-glue-operator/releases).
While we will provide more options, users are encouraged to enhance/adjust this for their purposes.

Since the project is a meta-controller, it needs to have access rights to all the resources it manages. 
When creating specialized roles for a deployment, roles should contain the union of the following access rights:

| Resource                                                                              | Verbs                                                      |
|---------------------------------------------------------------------------------------|------------------------------------------------------------|
| Child resources                                                                       | `["list", "watch", "create", "update", "patch", "delete"]` |
| Related resources                                                                     | `["list", "watch"]`                                        |
| Parent resources of `GlueOperators`                                                   | `["list", "watch", "patch"]`                               |
| `status` subresource of the parent and related resources, if a status template is set | `["patch"]`                                                |

Child resources are updated using `update` by default, `patch` is needed if [Server Side Apply](#applying-child-resources) is enabled.
For parent resources `patch` is needed to manage a finalizer. The access rights for the resources of the operator itself (`Glue`, `GlueOperator`
and reading the CRDs) can be found in `kubernetes.yml`.

Cluster and various (single or multiple) namespace-scoped deployments are supported.

### Passing configuration values

> [!NOTE]
> This section describes the versions **after** `0.13.0`. For `0.13.0` and older versions see the
> [documentation of that version](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/0.13.0/docs/reference.md#passing-configuration-values).

To pass configuration values use [environment variables](https://kubernetes.io/docs/tasks/inject-data-application/define-environment-variable-container/) for the `Deployment`.

To get the name of the environment variable from the name of the property, replace `.` and `-` with `_`
and convert it to upper case. For example `glue.controller.glue.label-selector` can be set using 
`GLUE_CONTROLLER_GLUE_LABEL_SELECTOR`. Properties can be also set as Java system properties, environment variables have precedence.

Generic options are the ones supported by the [configuration loader](https://javaoperatorsdk.io/docs/documentation/operations/configuration/)
of Java Operator SDK, with the prefix `glue.` instead of `josdk.`: 

- `glue.<property>` for the whole operator, for example `glue.reconciliation.concurrent-threads`, 
  `glue.reconciliation.termination-timeout` or `glue.informer.cache-sync-timeout`
- `glue.controller.<controller>.<property>` for a controller, where `<controller>` is either `glue` or `glue-operator`, for example
  `glue.controller.glue.namespaces`, `glue.controller.glue.label-selector` or `glue.controller.glue.retry.max-attempts`

Durations are in ISO-8601 format, like `PT30S`.

By default, all the namespaces are watched. If `namespaces` is set for the `glue` controller, child and related resources are
also watched only in those namespaces. The same applies to the parent resources with the `namespaces` of the `glue-operator` controller.

Options specific to this operator:

| Property                                         | Description                                                                                  | Default |
|--------------------------------------------------|----------------------------------------------------------------------------------------------|---------|
| `glue.operator.managed-glue-label`               | Comma-separated list of labels, see [below](#sharding-with-label-selectors)                  |         |
| `glue.operator.resource-label-selector`          | Semicolon-separated list of label selectors, see [below](#label-selectors-managed-resources) |         |
| `glue.operator.health-port`                      | Port of the health probe endpoints: `/health/live`, `/health/started` and `/health/ready`    | `8080`  |

Log levels can be set only with environment variables: `GLUE_OPERATOR_LOG_LEVEL` for the operator itself, and
`GLUE_OPERATOR_ROOT_LOG_LEVEL` for everything else.

#### Migrating from the Quarkus based versions

Up to version `0.13.0` the operator was based on Quarkus Operator SDK. The `quarkus.*` properties are **not** supported anymore.
The operator refuses to start if it finds an old property that limited its scope (label selectors, namespaces and managed labels),
since without that it would handle more resources than before. Other `quarkus.*` properties are ignored without a warning. 

| Old property                                                | New property                                          |
|-------------------------------------------------------------|-------------------------------------------------------|
| `quarkus.operator-sdk.controllers.<controller>.selector`    | `glue.controller.<controller>.label-selector`         |
| `quarkus.operator-sdk.controllers.<controller>.namespaces`  | `glue.controller.<controller>.namespaces`             |
| `quarkus.operator-sdk.namespaces`                           | set `namespaces` for both controllers                 |
| `glue.operator.glue-operator-managed-glue-label.<label>`    | `glue.operator.managed-glue-label`                    |
| `glue.operator.resource-label-selector.<resource type>`     | `glue.operator.resource-label-selector`               |
| `quarkus.http.port`                                         | `glue.operator.health-port`                           |
| `quarkus.log.level`                                         | `GLUE_OPERATOR_ROOT_LOG_LEVEL` environment variable   |

### Sharding with label selectors

The operator can be deployed to only target certain `Glue` or `GlueOperator` resources based on [label selectors](https://kubernetes.io/docs/concepts/overview/working-with-objects/labels/).
You can use the `label-selector` property of the controllers to set the label selector for the reconciler.

The configuration for `Glue` looks like:

`glue.controller.glue.label-selector=mylabel=myvalue` 

for `GlueOperator`:

`glue.controller.glue-operator.label-selector=mylabel=myvalue`

This will work with any label selector for `GlueOperator` and with simple label selectors for `Glue`,
thus in `key=value` or just `key` form. 


With `Glue` there is a caveat. `GlueOperator` works in a way that it creates a `Glue` resource for every 
custom resource tracked, so if there is a label selector defined for `Glue` it needs to add this label
to the `Glue` resource when it is created. Since it is not trivial to parse label selectors, in more 
complex forms of label selectors (other the ones mentioned above), the labels to add to the `Glue` resources
by a `GlueOperator` needs to be specified explicitly using 
[`glue.operator.managed-glue-label`](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/main/java/io/javaoperatorsdk/operator/glue/ControllerConfig.java) 
config key (which is a comma-separated list of labels). Therefore, for a label selector that specified two values for a glue:

`glue.controller.glue.label-selector=mylabel1=value1,mylabel2=value2`

you need to add the following configuration param:

`glue.operator.managed-glue-label=mylabel1=value1,mylabel2=value2`

This will ensure that the labels are added correctly to the `Glue`. See the related 
[integration test](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/java/io/javaoperatorsdk/operator/glue/GlueOperatorComplexLabelSelectorTest.java).

### Label selectors managed resources

For efficiency reasons, there is always one informer registered for a single resource type, even if there are more `Glue`-s or `GlueOperators` 
handled by a deployment that contains resources for the same type. For example, if there are multiple `Glues` managing `ConfigMaps` there will always be
just one informer for a `ConfigMap`.Therefore, label selectors can be configured only per resource type, not per `Glue` or `GlueOperator`.

To configure label selectors for resources use `glue.operator.resource-label-selector`. The value is a semicolon-separated list,
where every item consists of the identifier of the resource type and the label selector itself, separated by `=`.
The resource type is in the form: `[group/]version#kind`. For example to define a label selector for ConfigMaps set:

`glue.operator.resource-label-selector=v1#ConfigMap=mylabel=samplevalue`

or for both ConfigMaps and Deployments:

`glue.operator.resource-label-selector=v1#ConfigMap=mylabel=samplevalue;apps/v1#Deployment=mylabel=samplevalue`


## Qute templating engine extensions

[Qute templating engine](https://quarkus.io/guides/qute) is very flexible.
We extend it with only two additional functions: to decode and encode base64 values. More might come in the future.
You can call these on every string of byte array, using `decodeBase64` and `encodeBase64` keywords. Sample usage:

```yaml
 resourceTemplate: |
        apiVersion: v1
        kind: ConfigMap
        metadata:
          name: my-secret-copy
          namespace: namespace-a
        data:
          {#for entry in secret-to-copy.data}
            {entry.key}: {entry.value.decodeBase64}
          {/for}

```

See the complete example [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/glue/CopySecretToConfigMap.yaml).

### Handling missing values

If a template references a value that does not exist, the reconciliation fails. For optional values use the `?:` operator to provide a default value,
or `??` to check in string templates if the value is present:

```yaml
  resourceTemplate: |
    apiVersion: v1
    kind: ConfigMap
    metadata:
      name: my-config
    data:
      color: "{parent.spec.color ?: 'blue'}"
      {#if parent.spec.font??}
      font: "{parent.spec.font}"
      {/if}
```

## Known limitations

Limitations marked with [#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227) will be removed by that pull request.

- **Bulk resources** cannot be used with `dependsOn`, with `clusterScoped`, or in a namespace other than the namespace of the `Glue`.
  Also `matcher: NONE` has no effect on them. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
- **`dependsOn`** can only reference child resources that are listed before the actual one in `childResources`. ([#227](https://github.com/java-operator-sdk/kubernetes-glue-operator/pull/227))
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

## Implementation details and performance

Informers are used optimally, in terms of that, for every resource type only one informer is registered in the background. Event there are more `Glue` or `GlueOperator`
resources containing the same resource type. 

The templating and some of the Javascript condition is probably the most time-consuming and resource-intensive part which will 
be continuously improved in the follow-up releases. 

## Samples

1. [WebPage](https://github.com/java-operator-sdk/kubernetes-glue-operator/tree/main/src/test/resources/sample/webpage) `GlueOperator`, serves a static website from the cluster.
   To achieve this, it creates three resources a `Deployment` running Nginx, a `ConfigMap` that contains the HTML file an mounted to nginx, a `Service` and an optional `Ingress`
   to expose the static web page.
3. [Muatation Hook Deployment](https://github.com/java-operator-sdk/kubernetes-glue-operator/tree/main/src/test/resources/sample/mutation), described on the project home page.
4. [Additional `Glue` samples](https://github.com/java-operator-sdk/kubernetes-glue-operator/tree/main/src/test/resources/glue), note that these are used for integration testing.
5. [Additional `GlueOperator` samples](https://github.com/java-operator-sdk/kubernetes-glue-operator/tree/main/src/test/resources/glueoperator), also used for integration testing.

## Related documents

- [Dependent Resources documentation in Java Operator SDK](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/dependent-resources/)
- [Workflows documentation in Java Operator SDK](https://javaoperatorsdk.io/docs/documentation/dependent-resource-and-workflows/workflows/)
