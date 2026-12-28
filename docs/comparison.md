# Rationale and Comparison to Similar Solutions

There are other solutions comparable to *kubernetes-glue-operator* that work (or are limited to work) on top
of Kubernetes resources in a language-independent way and try to simplify the operator
development but make some compromises. *kubernetes-glue-operator* has some nice properties:

1. **input is only a custom resource** (`Glue` or `GlueOperator`) that makes it very easy to set up, maintain,
   and start with. You don't have to build the project, all you have to manage is `yaml` files (CRD, inputs, deployment)
   to create an operator.
   
2. **Supports ordered resource reconciliation** which is very helpful when you have a kind of a "workflow" in your controller
   when you have to wait until another resource is fully reconciled, maybe use its output (status) as an input for another resource.
   In practice, we see surprisingly a lot of such use cases, and especially could be important when managing external resources
   (more precisely Kubernetes objects that represent external resources)
 

You can reach the point with all such tools when it is not enough to cover your use case, in that case, there is no other
way than to implement the controller using a classic operator framework,
like [Java Operator SDK](https://github.com/operator-framework/java-operator-sdk) or [Operator SDK](https://sdk.operatorframework.io/).

However, when you just decide that you want to have a nice Kubernetes native way to manage your application/resources using Operators, such tools make 
it very easy to start with. Or if you are building a platform with simple abstractions over existing resources which are just compositions of other resources
this is probably the most elegant way to go.

As mentioned before there are solutions that are comparable to ours, and all of them have advantages and disadvantages:

- [metacontroller](https://github.com/metacontroller/metacontroller) - is a very interesting solution that allows
  to implement a controller in any programming language. Just like *kubernetes-glue-operator* it takes a custom resource as an input, which
  describes the Kubernetes resources that we are interested in - or watched/managed for a custom resource.
  However, it does not describe the desired state, that is up to you to implement in the form of a web service endpoint,
  where all the inputs are received and the output is a list of desired resources. 
    - **pros**: you can implement a controller in any programming language,
       that does not necessarily have a nice operator framework      
    - **cons**: it is still limited to Kubernetes resources, every reconciliation requires a web service call,
      this is problematic in cases when a huge number of resources are watched since the payload might
      be huge. Also, the endpoint still needs to be built and deployed.
  
  In summary *metacontroller* is a bit more generic solution at this moment,
  but with additional complexity to manage, and much harder to start with.
  Both can manage a dynamic number of child resources, see [bulk resources](/docs/reference.md#bulk-resources) in *kubernetes-glue-operator*.

- [Helm Operators](https://sdk.operatorframework.io/docs/building-operators/helm/tutorial/) - are a very efficient
  way to convert a helm chart into a controller. It also makes it very easy to start and use.
  However, the controller still needs to be built (the helm chart is not just an input configuration),
  does not handle related resources, and does not support ordering. In these terms it is a bit more limited
  than *kubernetes-glue-operator*.

- [Crossplane Composition](https://docs.crossplane.io/latest/composition/compositions/) - Crossplane is a framework to build control planes.
  A `CompositeResourceDefinition` defines a new API, and a `Composition` describes what to create for its instances, using a pipeline of functions.
  There are existing functions, for example for patching YAML or for Go templates, but you can also write your own in Go or Python.
  Since version 2 any Kubernetes resource can be composed.
    - **pros**: functions can contain arbitrary logic in a general-purpose programming language, and there is a big ecosystem of providers
      to manage external (cloud) resources.
    - **cons**: more components to operate, since every function is a package that runs in its own pod. It is up to the functions to implement
      conditional resources and ordering, while in *kubernetes-glue-operator* those are simple attributes. A `Composition` works only for
      an API defined by a `CompositeResourceDefinition`, not for already existing resource types.

- [Kro](https://github.com/kubernetes-sigs/kro) is conceptually very similar, and has a comparable feature set: it can also read
  existing resources, order the reconciliation, create resources conditionally, and manage collections of resources.
  The main differences:
    - A `ResourceGraphDefinition` of *kro* defines a new API, and *kro* generates the CRD for it. A `GlueOperator` works on top of an existing
      resource type, that can be a custom resource with your own CRD, or even a built-in Kubernetes resource like `Namespace`.
    - *kro* infers the order of the resources from the references between them, in *kubernetes-glue-operator* the order is
      explicitly defined with `dependsOn`.
    - *kro* uses CEL expressions, *kubernetes-glue-operator* uses Qute templates, and JavaScript for the conditions.
