package io.javaoperatorsdk.operator.glue;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.utils.Serialization;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.dependent.DependentResource;
import io.javaoperatorsdk.operator.glue.conditions.JavaScripCondition;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.customresource.glue.GlueSpec;
import io.javaoperatorsdk.operator.glue.reconciler.glue.GlueReconciler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JavaScripConditionTest {

  public static final String DR_NAME = "secondary";
  Context<Glue> mockContext = mock(Context.class);
  DependentResource<GenericKubernetesResource, Glue> dr = mock(DependentResource.class);
  Glue dummyGlue = new Glue();

  @BeforeEach
  void setup() {
    dummyGlue.setSpec(new GlueSpec());
  }

  @Test
  void javaScriptSimpleConditionTest() {

    var condition = new JavaScripCondition("""
        x = 1;
        x<2;
        """);

    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var res = condition.isMet(dr, dummyGlue, mockContext);
    assertThat(res).isTrue();
  }

  @Test
  void injectsTargetResourceResource() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            target.data.key1 == "val1";
        """);

    var res = condition.isMet(dr, dummyGlue, mockContext);
    assertThat(res).isTrue();
  }

  @Test
  void injectsSecondaryResourcesResource() {
    var cm = configMap();
    cm.getMetadata().getAnnotations().put(GlueReconciler.DEPENDENT_NAME_ANNOTATION_KEY, DR_NAME);
    cm.getMetadata().setNamespace(ChildResourceTestData.NAMESPACE);
    ChildResourceTestData.ownedBy(cm, "glue1");
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of(cm));
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(cm));

    Glue glue = ChildResourceTestData.glue("glue1");
    glue.getSpec().setChildResources(new ArrayList<>());
    var drSpec = new DependentResourceSpec();
    drSpec.setName(DR_NAME);
    drSpec.setResource(configMap());
    glue.getSpec().getChildResources().add(drSpec);

    var condition = new JavaScripCondition("""
            secondary.data.key1 == "val1";
        """);

    var res = condition.isMet(dr, glue, mockContext);
    assertThat(res).isTrue();
  }

  @Test
  void resourceCanBeNamedGlue() {
    // resources are global constants in the script, this one must not hide the host functions
    var cm = configMap();
    cm.getMetadata().getAnnotations().put(GlueReconciler.DEPENDENT_NAME_ANNOTATION_KEY, "glue");
    cm.getMetadata().setNamespace(ChildResourceTestData.NAMESPACE);
    ChildResourceTestData.ownedBy(cm, "glue1");
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of(cm));
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(cm));

    Glue glue = ChildResourceTestData.glue("glue1");
    glue.getSpec().setChildResources(new ArrayList<>());
    var drSpec = new DependentResourceSpec();
    drSpec.setName("glue");
    drSpec.setResource(configMap());
    glue.getSpec().getChildResources().add(drSpec);

    var condition = new JavaScripCondition("""
            glue.data.key1 == "val1" && target.data.key1 == "val1";
        """);

    var res = condition.isMet(dr, glue, mockContext);
    assertThat(res).isTrue();
  }

  @Test
  void evaluatesToFalse() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            target.data.key1 == "otherValue";
        """);

    var res = condition.isMet(dr, dummyGlue, mockContext);
    assertThat(res).isFalse();
  }

  @Test
  void worksWithoutTargetResource() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.empty());

    var condition = new JavaScripCondition("""
            typeof target === "undefined";
        """);

    var res = condition.isMet(dr, dummyGlue, mockContext);
    assertThat(res).isTrue();
  }

  @Test
  void throwsExceptionIfScriptFails() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            target.notExistingField.key1 == "val1";
        """);

    assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
        .isInstanceOf(GlueException.class)
        .hasMessageContaining("TypeError");
  }

  @Test
  void throwsExceptionOnSyntaxError() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            target.data.key1 == ;
        """);

    assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
        .isInstanceOf(GlueException.class)
        .hasMessageContaining("SyntaxError");
  }

  @Test
  void throwsExceptionIfScriptDoesNotEvaluateToBoolean() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            target.data.key1;
        """);

    assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
        .isInstanceOf(GlueException.class)
        .hasMessageContaining("val1");
  }

  @Test
  void limitsMemoryOfScript() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    // would need 128 MB, but terminates also if there is no limit
    var condition = new JavaScripCondition("""
            new Uint8Array(128 * 1024 * 1024).length > 0;
        """);

    assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
        .isInstanceOf(GlueException.class)
        .hasMessageContaining("out of memory");
  }

  @Test
  void limitsMemoryOfManySmallAllocations() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            const chunks = [];
            for (let i = 0; i < 2000; i++) {
              chunks.push(new Array(10000).fill(1.5));
            }
            true;
        """);

    assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
        .isInstanceOf(GlueException.class);
    // the failure does not affect later evaluations
    assertThat(new JavaScripCondition("true;").isMet(dr, dummyGlue, mockContext)).isTrue();
  }

  @Test
  void handlesLargeResource() {
    var cm = configMap();
    // the size limit of a ConfigMap is 1 MB
    cm.setAdditionalProperty("data", Map.of("key1", "x".repeat(1024 * 1024)));
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(cm));

    var condition = new JavaScripCondition("""
            target.data.key1.length === 1024 * 1024;
        """);

    assertThat(condition.isMet(dr, dummyGlue, mockContext)).isTrue();
  }

  @Test
  void excessiveOutputDoesNotFailCondition() {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("""
            for (let i = 0; i < 200; i++) {
              console.log("x".repeat(1000));
            }
            true;
        """);

    assertThat(condition.isMet(dr, dummyGlue, mockContext)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "while (true) {}",
      "while (true) { try { throw new Error(); } catch (e) {} finally { continue; } }",
      "/^(a+)+$/.test('a'.repeat(100) + 'b');"
  })
  void stopsScriptThatDoesNotTerminate(String script) {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition(script, Duration.ofMillis(500));

    assertTimeoutPreemptively(Duration.ofSeconds(10),
        () -> assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
            .isInstanceOf(GlueException.class)
            .hasMessageContaining("Timeout"));

    // the thread that evaluated the script is stopped too
    await().atMost(Duration.ofSeconds(5)).until(() -> Thread.getAllStackTraces().values().stream()
        .flatMap(Arrays::stream)
        .noneMatch(f -> f.getClassName().startsWith("io.roastedroot.quickjs4j")));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 500})
  void keepsInterruptedFlagIfInterruptedDuringEvaluation(int delayMillis) throws Exception {
    when(mockContext.getSecondaryResources(any())).thenReturn(Set.of());
    when(dr.getSecondaryResource(any(), any())).thenReturn(Optional.of(configMap()));

    var condition = new JavaScripCondition("while (true) {}");

    var evaluatingThread = Thread.currentThread();
    var interrupter = new Thread(() -> {
      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      evaluatingThread.interrupt();
    });

    try {
      interrupter.start();
      assertThatThrownBy(() -> condition.isMet(dr, dummyGlue, mockContext))
          .isInstanceOf(GlueException.class)
          .hasMessageContaining("interrupted");
    } finally {
      // also clears the flag
      assertThat(Thread.interrupted()).isTrue();
    }
  }

  private GenericKubernetesResource configMap() {
    try (InputStream is = JavaScripConditionTest.class.getResourceAsStream("/ConfigMap.yaml")) {
      return Serialization.unmarshal(is, GenericKubernetesResource.class);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }
}
