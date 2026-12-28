# Templating

All templates (both object and string-based) use [Qute templating engine](https://quarkus.io/guides/qute-reference). While objects allow only
placeholders, in string templates you can also use the sections of Qute, like `{#for}` and `{#if}`.
Note that Qute is used as a standalone library. Features that are provided by its Quarkus integration, for example the `str:`, `config:`
and `time:` namespaces, are not available.

Templates are used in the following attributes of [`Glue` and `GlueOperator`](reference.md):

| Object template                | String template                               |
|--------------------------------|-----------------------------------------------|
| `childResources.resource`      | `childResources.resourceTemplate`             |
| `relatedResources.statusPatch` | `relatedResources.statusPatchTemplate`        |
| `parent.status`                | `parent.statusTemplate`                       |
|                                | `glueMetadata.name`, `glueMetadata.namespace` |

See [referencing other resources](reference.md#referencing-other-resources) for what is available in the templates.

## Object templates

In object templates the values can be set using the placeholder notation from Qute:
```yaml
value: "{string.value}"
```
With this standard notation, the resulting value will always be enclosed in double quotes:
```yaml
value: "1"
```
Since there is no simple way to check if the referenced value is a string or other value
(boolean, numeric, etc) for non-string values, use double curly brackets:
```yaml
value: "{{nonstring.value}}"
```
which results in a value without the enclosing double quotes in the produced yaml:
```yaml
value: 1
```
The double curly brackets work only in object templates, and only if those enclose the whole value. In string templates just omit the quotes.

See sample [here](https://github.com/java-operator-sdk/kubernetes-glue-operator/blob/main/src/test/resources/sample/webpage/webpage.operator.yaml#L10).
Implementation wise, this is a preprocessor that strips the enclosing quotes and the additional curly brackets
before it is passed to Qute.
In the future, we might remove this obligation by checking the type
of the target value in the related schema.

## String templates

String templates are needed if the structure of the resource depends on the input, for example to iterate over a list,
or for optional attributes. They are mandatory for [bulk resources](reference.md#bulk-resources).

## Handling missing values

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

## Encoding and decoding base64 values

We extend Qute with only two additional functions: to decode and encode base64 values. More might come in the future.
You can call these on every string or byte array, using `decodeBase64` and `encodeBase64` keywords. Sample usage:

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

## Limitations

Values are not escaped, and some attribute names cannot be used with the dot notation, see [known limitations](reference.md#known-limitations).
