# Operations

This page describes how to deploy, configure and operate the operator. See the [reference](reference.md) for the `Glue` and `GlueOperator` resources.

## Deployment

Implementation is using [Java Operator SDK](https://github.com/operator-framework/java-operator-sdk),
see the supported [configuration options](#passing-configuration-values).

With every release, there are Kubernetes resources provided to make an initial deployment very simple.
See `kubernetes.yml` in [release assets](https://github.com/java-operator-sdk/kubernetes-glue-operator/releases).
While we will provide more options, users are encouraged to enhance/adjust this for their purposes.

Cluster and various (single or multiple) namespace-scoped deployments are supported.

### Access rights

Since the project is a meta-controller, it needs to have access rights to all the resources it manages.
When creating specialized roles for a deployment, roles should contain the union of the following access rights:

| Resource                                                                              | Verbs                                                      |
|---------------------------------------------------------------------------------------|------------------------------------------------------------|
| Child resources                                                                       | `["list", "watch", "create", "update", "patch", "delete"]` |
| Related resources                                                                     | `["list", "watch"]`                                        |
| Parent resources of `GlueOperators`                                                   | `["list", "watch", "patch"]`                               |
| `status` subresource of the parent and related resources, if a status template is set | `["patch"]`                                                |

Child resources are updated using `update` by default, `patch` is needed if [Server Side Apply](reference.md#applying-child-resources) is enabled.
For parent resources `patch` is needed to manage a finalizer. The access rights for the resources of the operator itself (`Glue`, `GlueOperator`
and reading the CRDs) can be found in `kubernetes.yml`.

## Configuration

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
also watched only in those namespaces: related resources from other namespaces are not found, and a child resource in another namespace is
created, but cannot be updated later. The same applies to the parent resources with the `namespaces` of the `glue-operator` controller.

Options specific to this operator:

| Property                                | Description                                                                                      | Default |
|-----------------------------------------|--------------------------------------------------------------------------------------------------|---------|
| `glue.operator.managed-glue-label`      | Comma-separated list of labels, see [below](#sharding-with-label-selectors)                      |         |
| `glue.operator.resource-label-selector` | Semicolon-separated list of label selectors, see [below](#label-selectors-for-managed-resources) |         |
| `glue.operator.health-port`             | Port of the health probe endpoints: `/health/live`, `/health/started` and `/health/ready`        | `8080`  |

Log levels can be set only with environment variables: `GLUE_OPERATOR_LOG_LEVEL` for the operator itself, and
`GLUE_OPERATOR_ROOT_LOG_LEVEL` for everything else.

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
complex forms of label selectors (other than the ones mentioned above), the labels to add to the `Glue` resources
by a `GlueOperator` need to be specified explicitly using
[`glue.operator.managed-glue-label`](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/main/java/io/javaoperatorsdk/operator/glue/ControllerConfig.java)
config key (which is a comma-separated list of labels). Therefore, for a label selector that specifies two values for a glue:

`glue.controller.glue.label-selector=mylabel1=value1,mylabel2=value2`

you need to add the following configuration param:

`glue.operator.managed-glue-label=mylabel1=value1,mylabel2=value2`

This will ensure that the labels are added correctly to the `Glue`. See the related
[integration test](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/java/io/javaoperatorsdk/operator/glue/GlueOperatorComplexLabelSelectorTest.java).

### Label selectors for managed resources

For efficiency reasons, there is always one informer registered for a single resource type, even if there are more `Glue`-s or `GlueOperators`
handled by a deployment that contains resources for the same type. For example, if there are multiple `Glues` managing `ConfigMaps` there will always be
just one informer for a `ConfigMap`. Therefore, label selectors can be configured only per resource type, not per `Glue` or `GlueOperator`.

To configure label selectors for resources use `glue.operator.resource-label-selector`. The value is a semicolon-separated list,
where every item consists of the identifier of the resource type and the label selector itself, separated by `=`.
The resource type is in the form: `[group/]version#kind`. For example to define a label selector for ConfigMaps set:

`glue.operator.resource-label-selector=v1#ConfigMap=mylabel=samplevalue`

or for both ConfigMaps and Deployments:

`glue.operator.resource-label-selector=v1#ConfigMap=mylabel=samplevalue;apps/v1#Deployment=mylabel=samplevalue`

## Performance

Informers are used optimally: for every resource type only one informer is registered in the background, even if there are more `Glue` or `GlueOperator`
resources containing the same resource type.

The templating and the evaluation of JavaScript conditions are probably the most time-consuming and resource-intensive parts, which will
be continuously improved in the follow-up releases.

## Troubleshooting

First check the [status](reference.md#status) of the `Glue` or `GlueOperator`:

```bash
kubectl get glue my-glue -o jsonpath='{.status}'
```

The error message in the status is truncated, the whole message can be found in the log of the operator. To see also the details of the reconciliation
set the log level (this restarts the operator, and works with versions after `0.13.0`):

```bash
kubectl logs -n default deployment/kubernetes-glue-operator
kubectl set env -n default deployment/kubernetes-glue-operator GLUE_OPERATOR_LOG_LEVEL=DEBUG
```

Typical problems:

| Symptom                                                        | Reason                                                                                                                                                                                                          |
|----------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `Key "..." not found in the map` or `Property "..." not found` | A template references a value or a resource that does not exist. See [handling missing values](templating.md#handling-missing-values), and [namespaces](#passing-configuration-values) if those are configured. |
| `ReferenceError: ... is not defined`                           | A `JSCondition` uses a child resource that does not exist yet, see [conditions](reference.md#built-in-conditions).                                                                                              |
| `SyntaxError` in a `JSCondition`                               | The script is invalid, uses `return`, or a resource has a name that is not a valid JavaScript variable name, see [known limitations](reference.md#known-limitations).                                           |
| `Non unique names found`                                       | The `name` has to be unique among all the child and related resources.                                                                                                                                          |
| `"dependentResource" is null`                                  | `dependsOn` references a child resource that is listed later, see [known limitations](reference.md#known-limitations).                                                                                          |
| `... already exists`                                           | The resource was not created by this `Glue`. Existing resources are not taken over.                                                                                                                             |
| `... is forbidden`                                             | The operator has no permission for the resource, see [access rights](#access-rights).                                                                                                                           |
| A resource is not created, but there is no error               | Its `condition` is not met, or a resource from `dependsOn` is not ready according to its `readyPostCondition`.                                                                                                  |
| A value removed from a template is still in the resource       | This is not detected as a change by default, see [applying child resources](reference.md#applying-child-resources).                                                                                             |
| A deleted parent resource is not removed                       | The parent has a finalizer (`io.javaoperatorsdk.operator.glue/<name of the glue>`) until its `Glue` is cleaned up. Check if the operator is running, and the status of the `Glue`.                              |
| `Properties not supported anymore` on startup                  | See [migrating from the Quarkus based versions](#migrating-from-the-quarkus-based-versions).                                                                                                                    |

## Migrating from the Quarkus based versions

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
