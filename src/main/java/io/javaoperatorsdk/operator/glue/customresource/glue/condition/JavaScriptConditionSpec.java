package io.javaoperatorsdk.operator.glue.customresource.glue.condition;

import java.util.Objects;

public class JavaScriptConditionSpec extends ConditionSpec {

  private String script;

  public String getScript() {
    return script;
  }

  public JavaScriptConditionSpec setScript(String script) {
    this.script = script;
    return this;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o)
      return true;
    if (o == null || getClass() != o.getClass())
      return false;
    return Objects.equals(script, ((JavaScriptConditionSpec) o).script);
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(script);
  }
}
