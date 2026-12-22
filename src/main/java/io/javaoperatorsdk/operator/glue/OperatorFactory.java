package io.javaoperatorsdk.operator.glue;

import java.util.HashSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.api.config.ConfigurationServiceOverrider;
import io.javaoperatorsdk.operator.api.config.ControllerConfigurationOverrider;
import io.javaoperatorsdk.operator.glue.reconciler.ValidationAndStatusHandler;
import io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler;
import io.javaoperatorsdk.operator.glue.reconciler.glue.InformerProducer;
import io.javaoperatorsdk.operator.glue.reconciler.glue.InformerRegister;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;
import io.javaoperatorsdk.operator.glue.templating.GenericTemplateHandler;
import io.javaoperatorsdk.operator.processing.retry.GenericRetry;

/** Wires the components of the operator together. */
public class OperatorFactory {

  private static final Logger log = LoggerFactory.getLogger(OperatorFactory.class);

  private OperatorFactory() {}

  /** Creates the operator with all the reconcilers registered, but does not start it. */
  public static Operator create(ControllerConfig config, KubernetesClient client) {
    var validationAndStatusHandler = new ValidationAndStatusHandler();
    var templateHandler = new GenericTemplateHandler();
    var informerRegister = new InformerRegister(new InformerProducer(), config);

    var operator = new Operator(o -> configureOperator(o, config, client));
    operator.register(
        new GlueReconciler(validationAndStatusHandler, informerRegister, templateHandler),
        o -> configureController(o, config, config.controllers().glue()));
    operator.register(
        new GlueOperatorReconciler(config, validationAndStatusHandler, templateHandler),
        o -> configureController(o, config, config.controllers().glueOperator()));
    return operator;
  }

  private static void configureOperator(ConfigurationServiceOverrider overrider,
      ControllerConfig config, KubernetesClient client) {
    overrider.withKubernetesClient(client)
        .checkingCRDAndValidateLocalModel(true)
        .withUseSSAToPatchPrimaryResource(false)
        .withSSABasedCreateUpdateMatchForDependentResources(false)
        // The default handler exits the process. Informers are registered for arbitrary resource
        // types here, a problem with one of those should not stop the others. It is reported by the
        // readiness probe.
        .withInformerStoppedHandler((informer, e) -> {
          if (e != null) {
            log.error("Informer stopped: {}", informer, e);
          }
        });
    config.concurrentReconciliationThreads()
        .ifPresent(overrider::withConcurrentReconciliationThreads);
    config.concurrentWorkflowThreads().ifPresent(overrider::withConcurrentWorkflowExecutorThreads);
    config.terminationTimeout().ifPresent(overrider::withReconciliationTerminationTimeout);
    config.cacheSyncTimeout().ifPresent(overrider::withCacheSyncTimeout);
  }

  private static <P extends HasMetadata> void configureController(
      ControllerConfigurationOverrider<P> overrider, ControllerConfig config,
      ControllerConfig.Controller controller) {
    controller.namespaces().or(config::namespaces)
        .ifPresent(namespaces -> overrider.settingNamespaces(new HashSet<>(namespaces)));
    controller.selector().ifPresent(overrider::withLabelSelector);
    controller.shardSelector().ifPresent(overrider::withShardSelector);
    controller.finalizer().ifPresent(overrider::withFinalizer);
    controller.maxReconciliationInterval().ifPresent(overrider::withReconciliationMaxInterval);
    overrider.withRetry(retry(controller.retry()));
  }

  private static GenericRetry retry(ControllerConfig.Retry config) {
    var retry = GenericRetry.defaultLimitedExponentialRetry();
    config.maxAttempts().ifPresent(retry::setMaxAttempts);
    config.interval().initial().ifPresent(retry::setInitialInterval);
    config.interval().multiplier().ifPresent(retry::setIntervalMultiplier);
    config.interval().max().ifPresent(retry::setMaxInterval);
    return retry;
  }

}
