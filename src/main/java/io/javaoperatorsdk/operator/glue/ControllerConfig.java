package io.javaoperatorsdk.operator.glue;

import java.util.LinkedHashMap;
import java.util.Map;

import io.javaoperatorsdk.operator.config.loader.ConfigProvider;

/**
 * Configuration specific to this operator. The generic options of the operator and the controllers
 * are handled by {@link io.javaoperatorsdk.operator.config.loader.ConfigLoader}.
 */
public class ControllerConfig {

  /**
   * Prefix of the generic options of the operator, handled by the configuration loader of Java
   * Operator SDK, instead of its default {@code josdk.}.
   */
  public static final String OPERATOR_KEY_PREFIX = "glue.";
  /** Prefix of the generic options of a controller, followed by its name and the option. */
  public static final String CONTROLLER_KEY_PREFIX = OPERATOR_KEY_PREFIX + "controller.";

  static final String PREFIX = OPERATOR_KEY_PREFIX + "operator.";
  static final String MANAGED_GLUE_LABEL_KEY = PREFIX + "managed-glue-label";
  static final String RESOURCE_LABEL_SELECTOR_KEY = PREFIX + "resource-label-selector";
  static final String HEALTH_PORT_KEY = PREFIX + "health-port";

  static final int DEFAULT_HEALTH_PORT = 8080;

  private final Map<String, String> managedGlueLabel;
  private final Map<String, String> resourceLabelSelector;
  private final int healthPort;

  public ControllerConfig(ConfigProvider provider) {
    managedGlueLabel = map(provider, MANAGED_GLUE_LABEL_KEY, ",");
    // label selectors might contain a comma
    resourceLabelSelector = map(provider, RESOURCE_LABEL_SELECTOR_KEY, ";");
    healthPort = provider.getValue(HEALTH_PORT_KEY, Integer.class).orElse(DEFAULT_HEALTH_PORT);
  }

  /** Labels added to the Glue resources created for a GlueOperator. */
  public Map<String, String> managedGlueLabel() {
    return managedGlueLabel;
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
