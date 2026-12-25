package io.javaoperatorsdk.operator.glue;

import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

import io.javaoperatorsdk.operator.api.reconciler.Constants;

/**
 * Detects properties of the Quarkus based versions that limited which resources the operator
 * handles. Ignoring those would silently extend the scope of the operator after an upgrade.
 */
class LegacyConfigCheck {

  private static final String QOSDK_PREFIX = "QUARKUS_OPERATOR_SDK_";
  // these were maps, where the key was part of the name of the property
  private static final String MANAGED_GLUE_LABEL_PREFIX =
      normalize("glue.operator.glue-operator-managed-glue-label") + "_";
  private static final String RESOURCE_LABEL_SELECTOR_PREFIX =
      normalize("glue.operator.resource-label-selector") + "_";

  private LegacyConfigCheck() {}

  /** @param properties by name, either in dotted or in environment variable format */
  static void failIfScopeIsLimited(Map<?, ?> properties) {
    var found = new TreeSet<String>();
    properties.forEach((name, value) -> {
      if (limitsScope(normalize(name.toString()), value.toString().trim())) {
        found.add(name.toString());
      }
    });
    if (!found.isEmpty()) {
      throw new GlueException("Properties not supported anymore: " + found
          + ". Without them the operator would handle more resources than before. See the migration"
          + " section of the reference documentation for the new names.");
    }
  }

  private static boolean limitsScope(String name, String value) {
    if (name.startsWith(MANAGED_GLUE_LABEL_PREFIX)
        || name.startsWith(RESOURCE_LABEL_SELECTOR_PREFIX)) {
      return true;
    }
    // watching all the namespaces was set explicitly in the released deployment manifest
    return name.startsWith(QOSDK_PREFIX)
        && (name.endsWith("_SELECTOR") || name.endsWith("_SELECTORS")
            || name.endsWith("_NAMESPACES"))
        && !value.isEmpty() && !value.equals(Constants.WATCH_ALL_NAMESPACES);
  }

  private static String normalize(String name) {
    return name.replaceAll("[^A-Za-z0-9]", "_").toUpperCase(Locale.ROOT);
  }

}
