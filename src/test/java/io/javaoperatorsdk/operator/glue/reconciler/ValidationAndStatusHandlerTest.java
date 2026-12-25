package io.javaoperatorsdk.operator.glue.reconciler;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.javaoperatorsdk.operator.glue.GlueException;
import io.javaoperatorsdk.operator.glue.customresource.glue.DependentResourceSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.GlueSpec;
import io.javaoperatorsdk.operator.glue.customresource.glue.RelatedResourceSpec;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationAndStatusHandlerTest {

  ValidationAndStatusHandler handler = new ValidationAndStatusHandler();

  @Test
  void dependsOnMustReferenceChildResources() {
    var spec = new GlueSpec();
    spec.setChildResources(List.of(
        new DependentResourceSpec().setName("first").setDependsOn(List.of("second", "related")),
        new DependentResourceSpec().setName("second")));
    spec.setRelatedResources(List.of(new RelatedResourceSpec().setName("related")));

    assertThatThrownBy(() -> handler.checkIfValidGlueSpec(spec))
        .isInstanceOf(GlueException.class)
        .hasMessage("Child resource first depends on unknown child resource(s): related");
  }

  @Test
  void dependsOnCycleIsRejected() {
    var spec = new GlueSpec();
    spec.setChildResources(List.of(
        new DependentResourceSpec().setName("a"),
        new DependentResourceSpec().setName("b").setDependsOn(List.of("a", "c")),
        new DependentResourceSpec().setName("c").setDependsOn(List.of("b"))));

    assertThatThrownBy(() -> handler.checkIfValidGlueSpec(spec))
        .isInstanceOf(GlueException.class)
        .hasMessage("Child resources depend on each other in a cycle: b -> c -> b");
  }

  @Test
  void dependsOnItselfIsRejected() {
    var spec = new GlueSpec();
    spec.setChildResources(List.of(
        new DependentResourceSpec().setName("a"),
        new DependentResourceSpec().setName("self").setDependsOn(List.of("self"))));

    assertThatThrownBy(() -> handler.checkIfValidGlueSpec(spec))
        .isInstanceOf(GlueException.class)
        .hasMessage("Child resources depend on each other in a cycle: self -> self");
  }

  @Test
  void dependsOnLaterDeclaredChildIsValid() {
    var spec = new GlueSpec();
    spec.setChildResources(List.of(
        new DependentResourceSpec().setName("first").setDependsOn(List.of("second")),
        new DependentResourceSpec().setName("second")));

    assertThatCode(() -> handler.checkIfValidGlueSpec(spec)).doesNotThrowAnyException();
  }
}
