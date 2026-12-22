package io.javaoperatorsdk.operator.glue;

import java.io.IOException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.javaoperatorsdk.operator.config.loader.provider.AggregatePriorityListConfigProvider;
import io.javaoperatorsdk.operator.config.loader.provider.EnvVarConfigProvider;
import io.javaoperatorsdk.operator.config.loader.provider.PropertiesConfigProvider;

public class Main {

  private static final Logger log = LoggerFactory.getLogger(Main.class);

  public static void main(String... args) {
    try {
      startOperator();
    } catch (Exception e) {
      log.error("Cannot start the operator", e);
      // threads of the health server or the Kubernetes client would keep the process alive
      System.exit(1);
    }
  }

  private static void startOperator() throws IOException {
    LegacyConfigCheck.failIfScopeIsLimited(System.getenv());
    LegacyConfigCheck.failIfScopeIsLimited(System.getProperties());

    var configProvider = new AggregatePriorityListConfigProvider(
        List.of(new EnvVarConfigProvider(), PropertiesConfigProvider.systemProperties()));
    var config = new ControllerConfig(configProvider);
    var operator =
        OperatorFactory.create(config, configProvider, new KubernetesClientBuilder().build());
    operator.installShutdownHook();

    // started first, so the probes are available while the caches are syncing
    new HealthServer(config.healthPort(), operator).start();
    operator.start();
  }

}
