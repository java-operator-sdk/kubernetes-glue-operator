package io.javaoperatorsdk.operator.glue;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.client.KubernetesClientBuilder;

public class Main {

  private static final Logger log = LoggerFactory.getLogger(Main.class);

  public static void main(String... args) throws IOException {
    var config = ConfigLoader.load();
    var operator = OperatorFactory.create(config, new KubernetesClientBuilder().build());
    operator.installShutdownHook();

    // started first, so the probes are available while the caches are syncing
    new HealthServer(config.healthPort().orElse(HealthServer.DEFAULT_PORT), operator).start();
    try {
      operator.start();
    } catch (RuntimeException e) {
      log.error("Cannot start the operator", e);
      // the thread of the health server would keep the process alive
      System.exit(1);
    }
  }

}
