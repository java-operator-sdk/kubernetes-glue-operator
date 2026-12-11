package io.javaoperatorsdk.operator.glue.customresource.glue.condition;

public class ReadyConditionSpec extends ConditionSpec {

  private final boolean negated;

  public ReadyConditionSpec(boolean negated) {
    this.negated = negated;
  }

  public ReadyConditionSpec() {
    this(false);
  }

  public boolean isNegated() {
    return negated;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o)
      return true;
    if (o == null || getClass() != o.getClass())
      return false;
    return negated == ((ReadyConditionSpec) o).negated;
  }

  @Override
  public int hashCode() {
    return Boolean.hashCode(negated);
  }
}
