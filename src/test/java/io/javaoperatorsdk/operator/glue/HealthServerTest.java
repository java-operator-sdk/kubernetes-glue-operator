package io.javaoperatorsdk.operator.glue;

import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class HealthServerTest {

  private final AtomicBoolean started = new AtomicBoolean();
  private final AtomicBoolean healthy = new AtomicBoolean();
  private HealthServer server;

  @BeforeEach
  void startServer() throws Exception {
    server = new HealthServer(0, started::get, healthy::get);
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/health", "/q/health"})
  void reportsStateOfOperator(String basePath) throws Exception {
    assertStatuses(basePath, 200, 503, 503);

    started.set(true);
    assertStatuses(basePath, 200, 200, 503);

    healthy.set(true);
    assertStatuses(basePath, 200, 200, 200);
  }

  @Test
  void stalledConnectionDoesNotBlockProbes() throws Exception {
    try (var socket = new Socket("localhost", server.port())) {
      socket.getOutputStream().write("GET /health/live HTTP/1.1\r\n".getBytes());
      socket.getOutputStream().flush();
      // to make sure that the server already started to process the incomplete request
      Thread.sleep(200);

      assertThat(status("/health/live")).isEqualTo(200);
    }
  }

  private void assertStatuses(String basePath, int live, int started, int ready) throws Exception {
    assertThat(status(basePath + "/live")).isEqualTo(live);
    assertThat(status(basePath + "/started")).isEqualTo(started);
    assertThat(status(basePath + "/ready")).isEqualTo(ready);
  }

  private int status(String path) throws Exception {
    var uri = URI.create("http://localhost:" + server.port() + path);
    try (var client = HttpClient.newHttpClient()) {
      return client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).build(),
          HttpResponse.BodyHandlers.discarding()).statusCode();
    }
  }

}
