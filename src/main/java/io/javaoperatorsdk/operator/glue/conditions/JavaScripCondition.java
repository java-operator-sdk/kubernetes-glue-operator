package io.javaoperatorsdk.operator.glue.conditions;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.script.*;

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

public class JavaScripCondition implements Condition<GenericKubernetesResource, Glue> {

  private static final Logger LOG = LoggerFactory.getLogger(JavaScripCondition.class);

  private static final String RESOURCE_AS_STRING_NAME_SUFFIX = "Str";
  private static final String TARGET_VARIABLE = "target";
  private static final Pattern JS_IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
  private static final Set<String> JS_RESERVED_WORDS = Set.of("await", "break", "case", "catch",
      "class", "const", "continue", "debugger", "default", "delete", "do", "else", "enum",
      "export", "extends", "false", "finally", "for", "function", "if", "implements", "import",
      "in", "instanceof", "interface", "let", "new", "null", "package", "private", "protected",
      "public", "return", "static", "super", "switch", "this", "throw", "true", "try", "typeof",
      "var", "void", "while", "with", "yield");

  private final String inputScript;

  public JavaScripCondition(String inputScript) {
    this.inputScript = inputScript;
  }

  @Override
  public boolean isMet(DependentResource<GenericKubernetesResource, Glue> dependentResource,
      Glue glue,
      Context<Glue> context) {
    try {
      var start = LocalDateTime.now();
      ScriptEngineManager manager = new ScriptEngineManager();
      ScriptEngine engine = manager.getEngineByName("js");

      StringBuilder finalScript = new StringBuilder();
      boolean targetPresent =
          addTargetResourceToScript(dependentResource, glue, context, engine, finalScript);
      addSecondaryResourceToScript(glue, context, engine, finalScript, targetPresent);

      finalScript.append("\n").append(inputScript);

      LOG.debug("Final Condition JS:\n{}", finalScript);

      CompiledScript script = ((Compilable) engine).compile(finalScript.toString());
      var res = (boolean) script.eval();
      LOG.debug("JS Condition evaluated as: {} within {}ms", res,
          ChronoUnit.MILLIS.between(start, LocalDateTime.now()));
      return res;
    } catch (ScriptException e) {
      throw new GlueException(e);
    }
  }

  private static void addSecondaryResourceToScript(Glue glue,
      Context<Glue> context,
      ScriptEngine engine, StringBuilder finalScript, boolean targetPresent) {
    Map<String, String> namedSecondaryResources =
        nameAndSerializeSecondaryResources(context, glue);
    namedSecondaryResources.forEach((k, v) -> {
      // a name that is not a valid variable name would make every condition of the Glue fail,
      // also the ones not using it (like "name#resourceName" of related resources)
      if (!isValidVariableName(k) || (targetPresent && TARGET_VARIABLE.equals(k))) {
        LOG.debug("Resource not accessible in JS condition, not a valid variable name: {}", k);
        return;
      }
      var stringKey = k + RESOURCE_AS_STRING_NAME_SUFFIX;
      engine.put(stringKey, v);
      finalScript.append("const ").append(k).append(" = JSON.parse(").append(stringKey)
          .append(");\n");
    });
  }

  public static boolean isValidVariableName(String name) {
    return JS_IDENTIFIER.matcher(name).matches() && !JS_RESERVED_WORDS.contains(name);
  }

  private static boolean addTargetResourceToScript(
      DependentResource<GenericKubernetesResource, Glue> dependentResource,
      Glue glue,
      Context<Glue> context, ScriptEngine engine, StringBuilder finalScript) {
    var target = dependentResource.getSecondaryResource(glue, context);
    target.ifPresent(t -> {
      engine.put("targetStr", Serialization.asJson(t));
      finalScript.append("const target = JSON.parse(targetStr);\n");
    });
    return target.isPresent();
  }

  private static Map<String, String> nameAndSerializeSecondaryResources(
      Context<Glue> context, Glue glue) {
    return Utils.getActualResourcesByNameInWorkflow(context, glue).entrySet().stream()
        .collect(Collectors.toMap(Map.Entry::getKey, e -> Serialization.asJson(e.getValue())));
  }

}
