# Getting Started

This guide deploys the operator to a local cluster, and creates an operator for a sample custom resource, just by applying a `GlueOperator`.

## Start Minikube/Kind

Start a local Kubernetes cluster using for example [Minikube](https://minikube.sigs.k8s.io/docs/start/) or [Kind](https://kind.sigs.k8s.io/docs/user/quick-start/#installation).

## Deploy the Operator

Apply the CustomResourceDefinitions:

```bash
kubectl apply -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glues.io.javaoperatorsdk.operator.glue-v1.yml -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glueoperators.io.javaoperatorsdk.operator.glue-v1.yml
```

Deploy the `kubernetes-glue-operator`, and wait until it is running:

```bash
kubectl apply -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/kubernetes.yml
kubectl rollout status -n default deployment/kubernetes-glue-operator
```

Note that this deployment gives the controller access to all the resources on the cluster, this is not what you might want in production.
See [access rights](operations.md#access-rights).

## Try out the [WebPage Sample](https://github.com/java-operator-sdk/kubernetes-glue-operator/tree/main/src/test/resources/sample/webpage)

First apply the CustomResourceDefinition for `WebPage`:

```bash
kubectl apply -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.crd.yaml
```

Apply the `GlueOperator` for `WebPage`:

```bash
kubectl apply -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.operator.yaml
```

Create a new static `WebPage`:

```bash
kubectl apply -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.sample.yaml
```

### Check the result

The operator creates a `Glue` for the `WebPage`, and the resources defined in the `GlueOperator`:

```bash
kubectl get glue webpage1-webpage
kubectl get configmap,deployment,service webpage1
```

To open the page with Minikube:

```bash
minikube service webpage1
```

With Kind, or any other cluster, forward a port, and open http://localhost:8080:

```bash
kubectl port-forward service/webpage1 8080:80
```

If something is missing see [troubleshooting](operations.md#troubleshooting).

### Change the custom resource

The `Ingress` is created only if `.spec.exposed` is `true`. Change it, and check that the `Ingress` is there:

```bash
kubectl patch webpage webpage1 --type merge -p '{"spec":{"exposed":true}}'
kubectl get ingress webpage1
```

If you set the value back to `false`, the `Ingress` is deleted. (To access the page through the `Ingress` an ingress controller is needed in the cluster.)

## Clean up

Delete the `WebPage` first. The operator has to be running at this point, since it cleans up the created resources:

```bash
kubectl delete -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.sample.yaml
kubectl delete -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.operator.yaml
kubectl delete -f https://raw.githubusercontent.com/java-operator-sdk/kubernetes-glue-operator/main/src/test/resources/sample/webpage/webpage.crd.yaml
```

Then delete the operator and its CustomResourceDefinitions:

```bash
kubectl delete -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/kubernetes.yml
kubectl delete -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glues.io.javaoperatorsdk.operator.glue-v1.yml -f https://github.com/java-operator-sdk/kubernetes-glue-operator/releases/latest/download/glueoperators.io.javaoperatorsdk.operator.glue-v1.yml
```

## Next steps

- See more [samples](sample-index.md)
- Learn about the attributes of the resources in the [reference documentation](reference.md), and how to write [templates](templating.md)
- Prepare a production deployment, see [operations](operations.md)
