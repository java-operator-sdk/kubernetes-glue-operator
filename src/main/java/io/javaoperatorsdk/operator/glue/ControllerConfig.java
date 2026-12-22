package io.javaoperatorsdk.operator.glue;

import java.util.LinkedHashMap;
import java.util.Map;

import io.javaoperatorsdk.operator.config.loader.ConfigProvider;

/**
 * Configuration specific to this operator. The generic options of the operator and the controllers
 * are handled by {@link io.javaoperatorsdk.operator.config.loader.ConfigLoader}.
 */
public class ControllerConfig {

  static final String PREFIX = "glue.operator.";
  static final String MANAGED_GLUE_LABEL_KEY = PREFIX + "glue-operator-managed-glue-label";
  static final String RESOURCE_LABEL_SELECTOR_KEY = PREFIX + "resource-label-selector";
  static final String HEALTH_PORT_KEY = PREFIX + "health-port";

  static final int DEFAULT_HEALTH_PORT = 8080;

  private final Map<String, String> glueOperatorManagedGlueLabel;
  private final Map<String, String> resourceLabelSelector;
  private final int healthPort;

  public ControllerConfig(ConfigProvider provider) {
    glueOperatorManagedGlueLabel = map(provider, MANAGED_GLUE_LABEL_KEY, ",");
    // label selectors might contain a comma
    resourceLabelSelector = map(provider, RESOURCE_LABEL_SELECTOR_KEY, ";");
    healthPort = provider.getValue(HEALTH_PORT_KEY, Integer.class).orElse(DEFAULT_HEALTH_PORT);
  }

  /** Labels added to the Glue resources created for a GlueOperator. */
  public Map<String, String> glueOperatorManagedGlueLabel() {
    return glueOperatorManagedGlueLabel;
  }

  /** Label selectors by resource type, in form '[group/]version#kind'. */
  public Map<String, String> resourceLabelSelector() {
    return resourceLabelSelector;
  }

  /** Port of the health probe endpoints. */
  public int healthPort() {
    return healthPort;
  }

  /** Parses 'key=value' entries, only the first '=' is a separator in an entry. */
  private static Map<String, String> map(ConfigProvider provider, String key, String separator) {
    Map<String, String> res = new LinkedHashMap<>();
    for (var entry : provider.getValue(key, String.class).orElse("").split(separator)) {
      if (entry.isBlank()) {
        continue;
      }
      var parts = entry.split("=", 2);
      if (parts.length != 2 || parts[0].isBlank()) {
        throw new GlueException(
            "Invalid value for " + key + ", expected 'key=value' but found: " + entry);
      }
      res.put(parts[0].trim(), parts[1].trim());
    }
    return res;
  }

}
