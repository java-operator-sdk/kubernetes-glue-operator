package io.javaoperatorsdk.operator.glue;


import java.util.Map;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;

import static io.javaoperatorsdk.operator.glue.TestUtils.INITIAL_RECONCILE_WAIT_TIMEOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

public class GlueLabelSelectorTest extends TestBase {


  public static final String LABEL_KEY = "test-glue";
  public static final String LABEL_VALUE = "true";

  @Test
  void testLabelSelectorHandling() {
    Glue glue =
        TestUtils.loadGlue("/glue/SimpleGlue.yaml");
    glue = create(glue);

    await().pollDelay(INITIAL_RECONCILE_WAIT_TIMEOUT).untilAsserted(() -> {
      assertThat(get(ConfigMap.class, "simple-glue-configmap")).isNull();
    });

    glue.getMetadata().getLabels().put(LABEL_KEY, LABEL_VALUE);
    update(glue);

    await().untilAsserted(() -> {
      assertThat(get(ConfigMap.class, "simple-glue-configmap")).isNotNull();
    });
  }

  @Override
  protected Map<String, String> configOverrides() {
    return Map.of(
        "glue.operator.controllers.glue.selector",
        LABEL_KEY + "=" + LABEL_VALUE);
  }

}
