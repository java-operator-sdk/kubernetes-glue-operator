package io.javaoperatorsdk.operator.glue;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.javaoperatorsdk.operator.glue.customresource.TestCustomResource;
import io.javaoperatorsdk.operator.glue.customresource.TestCustomResource2;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.glue.reconciler.operator.GlueOperatorReconciler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

public class GlueOperatorComplexLabelSelectorTest extends TestBase {

  public static final String GLUE_LABEL_KEY1 = "test-glue1";
  public static final String GLUE_LABEL_KEY2 = "test-glue2";
  public static final String LABEL_VALUE = "true";

  @BeforeEach
  void applyCRD() {
    TestUtils.applyTestCrd(client, TestCustomResource.class, TestCustomResource2.class);
  }

  @Test
  void testGlueOperatorLabelSelector() {
    create(TestUtils
        .loadGlueOperator("/glueoperator/SimpleGlueOperator.yaml"));

    var testCR = create(TestData.testCustomResource());

    await().untilAsserted(() -> {
      assertThat(get(ConfigMap.class, testCR.getMetadata().getName())).isNotNull();
      var glue = get(Glue.class, GlueOperatorReconciler.glueName(testCR.getMetadata().getName(),
          testCR.getKind()));
      assertThat(glue).isNotNull();
      assertThat(glue.getMetadata().getLabels())
          .containsEntry(GLUE_LABEL_KEY1, LABEL_VALUE)
          .containsEntry(GLUE_LABEL_KEY2, LABEL_VALUE);
    });

    delete(testCR);
    await().timeout(TestUtils.GC_WAIT_TIMEOUT).untilAsserted(() -> {
      var glue = get(Glue.class, GlueOperatorReconciler.glueName(testCR.getMetadata().getName(),
          testCR.getKind()));
      assertThat(glue).isNull();
    });
  }

  @Override
  protected Map<String, String> configOverrides() {
    return Map.of(
        "glue.operator.controllers.glue.selector",
        // complex label selector with 2 values checked
        GLUE_LABEL_KEY1 + "=" + LABEL_VALUE + "," + GLUE_LABEL_KEY2 + "=" + LABEL_VALUE,
        // explicit labels added to glue
        "glue.operator.glue-operator-managed-glue-label." + GLUE_LABEL_KEY1, LABEL_VALUE,
        "glue.operator.glue-operator-managed-glue-label." + GLUE_LABEL_KEY2, LABEL_VALUE);
  }

}
