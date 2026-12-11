package io.javaoperatorsdk.operator.glue.customresource.glue;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.client.utils.Serialization;

import static org.assertj.core.api.Assertions.assertThat;

class GlueSpecTest {

  static final String GLUE = """
      apiVersion: io.javaoperatorsdk.operator.glue/v1beta1
      kind: Glue
      metadata:
        name: glue1
      spec:
        childResources:
          - name: configMap1
            readyPostCondition:
              type: ReadyCondition
              negated: false
            condition:
              type: JSCondition
              script: |
                parent.spec.exposed == true;
            resource:
              apiVersion: v1
              kind: ConfigMap
              metadata:
                name: cm1
        relatedResources:
          - name: parent
            apiVersion: v1
            kind: Secret
            resourceNames: ["secret1"]
            statusPatchTemplate: |
              ready: true
      """;

  @Test
  void equalForSameContent() {
    var spec1 = spec(GLUE);
    var spec2 = spec(GLUE);

    assertThat(spec1).isEqualTo(spec2);
    assertThat(spec1).hasSameHashCodeAs(spec2);
  }

  @Test
  void notEqualIfRelatedResourcesDiffer() {
    assertThat(spec(GLUE))
        .isNotEqualTo(spec(GLUE.replace("ready: true", "ready: false")))
        .isNotEqualTo(spec(GLUE.replace("[\"secret1\"]", "[\"secret2\"]")));
  }

  @Test
  void notEqualIfConditionsDiffer() {
    assertThat(spec(GLUE))
        .isNotEqualTo(spec(GLUE.replace("exposed == true", "exposed == false")))
        .isNotEqualTo(spec(GLUE.replace("negated: false", "negated: true")));
  }

  private static GlueSpec spec(String glue) {
    return Serialization.unmarshal(glue, Glue.class).getSpec();
  }
}
