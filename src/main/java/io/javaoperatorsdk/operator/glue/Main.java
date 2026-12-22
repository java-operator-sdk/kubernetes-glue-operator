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

  public static void main(String... args) throws IOException {
    var configProvider = new AggregatePriorityListConfigProvider(
        List.of(new EnvVarConfigProvider(), PropertiesConfigProvider.systemProperties()));
    var operator = OperatorFactory.create(configProvider, new KubernetesClientBuilder().build());
    operator.installShutdownHook();

    // started first, so the probes are available while the caches are syncing
    new HealthServer(ControllerConfig.from(configProvider).healthPort(), operator).start();
    try {
      operator.start();
    } catch (RuntimeException e) {
      log.error("Cannot start the operator", e);
      // the thread of the health server would keep the process alive
      System.exit(1);
    }
  }

}
