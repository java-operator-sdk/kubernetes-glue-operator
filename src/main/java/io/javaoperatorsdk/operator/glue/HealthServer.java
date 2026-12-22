package io.javaoperatorsdk.operator.glue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.function.BooleanSupplier;

import io.javaoperatorsdk.operator.Operator;

import com.sun.net.httpserver.HttpServer;

/** Exposes the health of the operator over HTTP for the Kubernetes probes. */
public class HealthServer implements AutoCloseable {

  public static final int DEFAULT_PORT = 8080;

  // '/q/health' is the path used by the Quarkus based versions, kept for existing deployments
  private static final List<String> BASE_PATHS = List.of("/health", "/q/health");

  private final HttpServer server;

  public HealthServer(int port, Operator operator) throws IOException {
    this(port, () -> operator.getRuntimeInfo().isStarted(),
        () -> operator.getRuntimeInfo().allEventSourcesAreHealthy());
  }

  HealthServer(int port, BooleanSupplier started, BooleanSupplier healthy) throws IOException {
    server = HttpServer.create(new InetSocketAddress(port), 0);
    for (var basePath : BASE_PATHS) {
      addProbe(basePath + "/live", () -> true);
      addProbe(basePath + "/started", started);
      addProbe(basePath + "/ready", () -> started.getAsBoolean() && healthy.getAsBoolean());
    }
  }

  private void addProbe(String path, BooleanSupplier check) {
    server.createContext(path, exchange -> {
      try (exchange) {
        exchange.sendResponseHeaders(check.getAsBoolean() ? 200 : 503, -1);
      }
    });
  }

  public void start() {
    server.start();
  }

  int port() {
    return server.getAddress().getPort();
  }

  @Override
  public void close() {
    server.stop(0);
  }

}
