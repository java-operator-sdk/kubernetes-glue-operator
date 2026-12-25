package io.javaoperatorsdk.operator.glue.conditions;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.utils.Serialization;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.dependent.DependentResource;
import io.javaoperatorsdk.operator.glue.GlueException;
import io.javaoperatorsdk.operator.glue.Utils;
import io.javaoperatorsdk.operator.glue.customresource.glue.Glue;
import io.javaoperatorsdk.operator.processing.dependent.workflow.Condition;
import io.roastedroot.quickjs4j.core.Builtins;
import io.roastedroot.quickjs4j.core.Engine;
import io.roastedroot.quickjs4j.core.GuestException;
import io.roastedroot.quickjs4j.core.HostFunction;
import io.roastedroot.quickjs4j.core.JsonCodec;
import io.roastedroot.quickjs4j.core.Runner;
import io.roastedroot.quickjs4j.jackson3.Jackson3Codec;

/**
 * Evaluates a condition script with <a href="https://bellard.org/quickjs/">QuickJS</a>, running as
 * WebAssembly on the JVM through <a href="https://github.com/roastedroot/quickjs4j">quickjs4j</a>.
 */
public class JavaScripCondition implements Condition<GenericKubernetesResource, Glue> {

  private static final Logger LOG = LoggerFactory.getLogger(JavaScripCondition.class);

  private static final String TARGET_RESOURCE_NAME = "target";

  // host functions are exposed to the scripts as glue.<function>(...)
  private static final String HOST_MODULE = "glue";
  private static final String SCRIPT_FUNCTION = "script";
  private static final String RESOURCE_FUNCTION = "resource";
  private static final String SET_RESULT_FUNCTION = "setResult";
  private static final String SET_ERROR_FUNCTION = "setError";

  // QuickJS runs the top level code as a strict mode ES module, which has no completion value.
  // An indirect eval runs the condition as a sloppy mode global script instead, and returns the
  // value of its last expression, the same way a javax.script engine does.
  private static final String ENTRYPOINT = """
      try {
        glue.setResult((0, eval)(glue.script()));
      } catch (e) {
        glue.setError(String(e) + (e && e.stack ? "\\n" + e.stack : ""));
      }
      """;

  private static final JsonCodec JSON_CODEC = Jackson3Codec.builder().build();

  private final String inputScript;

  public JavaScripCondition(String inputScript) {
    this.inputScript = inputScript;
  }

  @Override
  public boolean isMet(DependentResource<GenericKubernetesResource, Glue> dependentResource,
      Glue glue,
      Context<Glue> context) {
    var start = LocalDateTime.now();
    Map<String, String> resources = new HashMap<>();
    StringBuilder finalScript = new StringBuilder();
    addTargetResourceToScript(dependentResource, glue, context, resources, finalScript);
    addSecondaryResourceToScript(glue, context, resources, finalScript);

    finalScript.append("\n").append(inputScript);

    LOG.debug("Final Condition JS:\n{}", finalScript);

    var result = new AtomicReference<>();
    var error = new AtomicReference<String>();
    var builtins = Builtins.builder(HOST_MODULE)
        .addVoidToString(SCRIPT_FUNCTION, finalScript::toString)
        .addStringToString(RESOURCE_FUNCTION, resources::get)
        .add(new HostFunction(SET_RESULT_FUNCTION, List.of(Object.class), Void.class, args -> {
          result.set(args.get(0));
          return null;
        }))
        .addStringToVoid(SET_ERROR_FUNCTION, error::set)
        .build();
    var engine = Engine.builder().withJsonCodec(JSON_CODEC).addBuiltins(builtins).build();
    try (var runner = Runner.builder().withEngine(engine).build()) {
      runner.compileAndExec(ENTRYPOINT);
      var output = runner.stdout();
      if (!output.isBlank()) {
        LOG.info("JS Condition output:\n{}", output);
      }
    } catch (GuestException e) {
      throw new GlueException(e);
    }

    if (error.get() != null) {
      throw new GlueException("JS Condition failed: " + error.get());
    }
    if (!(result.get() instanceof Boolean res)) {
      throw new GlueException(
          "JS Condition should evaluate to a boolean, but evaluated to: " + result.get());
    }
    LOG.debug("JS Condition evaluated as: {} within {}ms", res,
        ChronoUnit.MILLIS.between(start, LocalDateTime.now()));
    return res;
  }

  private static void addSecondaryResourceToScript(Glue glue,
      Context<Glue> context,
      Map<String, String> resources, StringBuilder finalScript) {
    Map<String, String> namedSecondaryResources =
        nameAndSerializeSecondaryResources(context, glue);
    namedSecondaryResources.forEach((k, v) -> addResourceToScript(k, v, resources, finalScript));
  }

  private static void addTargetResourceToScript(
      DependentResource<GenericKubernetesResource, Glue> dependentResource,
      Glue glue,
      Context<Glue> context, Map<String, String> resources, StringBuilder finalScript) {
    var target = dependentResource.getSecondaryResource(glue, context);
    target.ifPresent(t -> addResourceToScript(TARGET_RESOURCE_NAME, Serialization.asJson(t),
        resources, finalScript));
  }

  private static void addResourceToScript(String name, String json,
      Map<String, String> resources, StringBuilder finalScript) {
    resources.put(name, json);
    finalScript.append("const ").append(name).append(" = JSON.parse(")
        .append(HOST_MODULE).append(".").append(RESOURCE_FUNCTION)
        .append("(").append(JSON_CODEC.toJson(name, String.class)).append("));\n");
  }

  private static Map<String, String> nameAndSerializeSecondaryResources(
      Context<Glue> context, Glue glue) {
    return Utils.getActualResourcesByNameInWorkflow(context, glue).entrySet().stream()
        .collect(Collectors.toMap(Map.Entry::getKey, e -> Serialization.asJson(e.getValue())));
  }

}
