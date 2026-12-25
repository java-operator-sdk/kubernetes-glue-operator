package io.javaoperatorsdk.operator.glue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.api.config.ConfigurationServiceOverrider;
import io.javaoperatorsdk.operator.config.loader.ConfigLoader;
import io.javaoperatorsdk.operator.config.loader.ConfigProvider;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.operator.GlueOperator;
import io.javaoperatorsdk.operator.glue.reconciler.ValidationAndStatusHandler;
import io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler;
import io.javaoperatorsdk.operator.glue.reconciler.glue.InformerProducer;
import io.javaoperatorsdk.operator.glue.reconciler.glue.InformerRegister;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;
import io.javaoperatorsdk.operator.glue.templating.GenericTemplateHandler;

/** Wires the components of the operator together. */
public class OperatorFactory {

  private static final Logger log = LoggerFactory.getLogger(OperatorFactory.class);

  private OperatorFactory() {}

  /** Creates the operator with all the reconcilers registered, but does not start it. */
  public static Operator create(ControllerConfig config, ConfigProvider configProvider,
      KubernetesClient client) {
    var configLoader = new ConfigLoader(configProvider, ControllerConfig.CONTROLLER_KEY_PREFIX,
        ControllerConfig.OPERATOR_KEY_PREFIX);
    var validationAndStatusHandler = new ValidationAndStatusHandler();
    var templateHandler = new GenericTemplateHandler();
    var informerRegister = new InformerRegister(new InformerProducer(), config);

    var operator = new Operator(overrider -> {
      setDefaults(overrider, client);
      configLoader.applyConfigs().accept(overrider);
    });
    var glueController = operator.register(
        new GlueReconciler(validationAndStatusHandler, informerRegister, templateHandler),
        configLoader.applyControllerConfigs(GlueReconciler.GLUE_RECONCILER_NAME));
    var glueLabelSelector =
        glueController.getConfiguration().getInformerConfig().getLabelSelector();
    operator.register(
        new GlueOperatorReconciler(config, glueLabelSelector, validationAndStatusHandler,
            templateHandler),
        configLoader.applyControllerConfigs(GlueOperatorReconciler.GLUE_OPERATOR_RECONCILER_NAME));
    return operator;
  }

  private static void setDefaults(ConfigurationServiceOverrider overrider,
      KubernetesClient client) {
    overrider.withKubernetesClient(client)
        .checkingCRDAndValidateLocalModel(true)
        .withUseSSAToPatchPrimaryResource(false)
        .withSSABasedCreateUpdateMatchForDependentResources(false)
        .withInformerStoppedHandler((informer, e) -> {
          if (e != null) {
            log.error("Informer stopped: {}", informer, e);
          }
          if (isFatal(informer, e)) {
            log.error("The operator cannot work without the informer, exiting");
            System.exit(1);
          }
        });
  }

  /**
   * Informers are registered for arbitrary resource types, a problem with one of those should not
   * stop the others, it is only reported by the readiness probe. But without the informers of its
   * own custom resources the operator would do nothing, so it needs to be restarted. Errors before
   * the first sync are handled by the startup of the operator.
   */
  static boolean isFatal(SharedIndexInformer<?> informer, Throwable e) {
    var type = informer.getApiTypeClass();
    return e != null && informer.hasSynced()
        && (Glue.class.equals(type) || GlueOperator.class.equals(type));
  }

}
