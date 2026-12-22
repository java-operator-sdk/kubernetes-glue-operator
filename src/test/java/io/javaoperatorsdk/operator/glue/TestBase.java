package io.javaoperatorsdk.operator.glue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Namespace;
import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import io.fabric8.kubernetes.client.utils.KubernetesResourceUtil;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.config.loader.provider.PropertiesConfigProvider;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.operator.GlueOperator;

import static io.javaoperatorsdk.operator.glue.TestUtils.loadGlue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Runs the operator locally, against the cluster from the current kube config. The operator is
 * started once per test class.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class TestBase {

  public static final int GC_TIMEOUT_SEC = 120;
  public static final Duration GC_TIMEOUT = Duration.ofSeconds(GC_TIMEOUT_SEC);

  protected KubernetesClient client;

  protected String testNamespace;

  private Operator operator;

  /** Configuration properties of the operator specific to the test class. */
  protected Map<String, String> configOverrides() {
    return Map.of();
  }

  @BeforeAll
  void startOperator() {
    client = new KubernetesClientBuilder().build();
    TestUtils.applyCrd(client, Glue.class, GlueOperator.class);
    // the operator closes its own client when stopped
    var properties = new Properties();
    properties.putAll(configOverrides());
    var configProvider = new PropertiesConfigProvider(properties);
    operator = OperatorFactory.create(new ControllerConfig(configProvider), configProvider,
        new KubernetesClientBuilder().build());
    operator.start();
  }

  @AfterAll
  void stopOperator() {
    if (operator != null) {
      operator.stop();
    }
    client.close();
  }

  @BeforeEach
  public void prepareNamespace(TestInfo testInfo) {
    testInfo.getTestMethod()
        .ifPresent(method -> testNamespace = KubernetesResourceUtil.sanitizeName(method.getName()));

    createNamespace(testNamespace);
  }

  @AfterEach
  void cleanupNamespace() {
    client.namespaces().withName(testNamespace).delete();
    await().timeout(Duration.ofSeconds(GC_TIMEOUT_SEC)).untilAsserted(() -> {
      var ns = client.namespaces().withName(testNamespace).get();
      assertThat(ns).isNull();
    });
  }

  protected Namespace createNamespace(String name) {
    return client.namespaces().resource(namespace(name)).createOr(NonDeletingOperation::update);
  }

  protected Namespace namespace(String name) {
    return new NamespaceBuilder().withMetadata(new ObjectMetaBuilder()
        .withName(name)
        .build()).build();
  }

  protected Glue createGlue(String path) {
    return create(loadGlue(path));
  }

  protected <T extends HasMetadata> T create(T resource) {
    return client.resource(resource).inNamespace(testNamespace).create();
  }

  protected <T extends HasMetadata> T createOrUpdate(T resource) {
    return client.resource(resource).inNamespace(testNamespace)
        .createOr(NonDeletingOperation::update);
  }

  protected <T extends HasMetadata> T get(Class<T> clazz, String name) {
    return client.resources(clazz).inNamespace(testNamespace).withName(name).get();
  }

  protected <T extends HasMetadata> T get(Class<T> clazz, String name, String namespace) {
    return client.resources(clazz).inNamespace(namespace).withName(name).get();
  }

  protected <T extends HasMetadata> List<T> list(Class<T> clazz) {
    return client.resources(clazz).inNamespace(testNamespace).list().getItems();
  }

  protected <T extends HasMetadata> List<T> getRelatedList(Class<T> clazz, String ownerName) {
    return list(clazz).stream()
        .filter(cm -> !cm.getMetadata().getOwnerReferences().isEmpty()
            && cm.getMetadata().getOwnerReferences()
                .get(0).getName().equals(ownerName))
        .toList();
  }

  protected <T extends HasMetadata> T update(T resource) {
    resource.getMetadata().setResourceVersion(null);
    return client.resource(resource).inNamespace(testNamespace).update();
  }

  protected void delete(HasMetadata resource) {
    client.resource(resource).inNamespace(testNamespace).delete();
  }

  protected void deleteInOwnNamespace(HasMetadata resource) {
    client.resource(resource).delete();
  }

}
