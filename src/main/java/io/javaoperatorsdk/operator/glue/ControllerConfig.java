package io.javaoperatorsdk.operator.glue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import io.javaoperatorsdk.operator.config.loader.ConfigProvider;

/**
 * Configuration specific to this operator. The generic options of the operator and the controllers
 * are handled by {@link io.javaoperatorsdk.operator.config.loader.ConfigLoader}.
 *
 * @param glueOperatorManagedGlueLabel labels added to the Glue resources created for a GlueOperator
 * @param resourceLabelSelector label selectors by resource type, in form '[group/]version#kind'
 * @param healthPort port of the health probe endpoints
 */
public record ControllerConfig(Map<String,String>glueOperatorManagedGlueLabel,Map<String,String>resourceLabelSelector,int healthPort){

static final String PREFIX="glue.operator.";static final String MANAGED_GLUE_LABEL_KEY=PREFIX+"glue-operator-managed-glue-label";static final String RESOURCE_LABEL_SELECTOR_KEY=PREFIX+"resource-label-selector";static final String HEALTH_PORT_KEY=PREFIX+"health-port";

static final int DEFAULT_HEALTH_PORT=8080;

public static ControllerConfig from(ConfigProvider provider){return new ControllerConfig(map(provider,MANAGED_GLUE_LABEL_KEY,","),
// label selectors might contain a comma
map(provider,RESOURCE_LABEL_SELECTOR_KEY,";"),provider.getValue(HEALTH_PORT_KEY,Integer.class).orElse(DEFAULT_HEALTH_PORT));}

/** Parses 'key=value' entries, only the first '=' is a separator in an entry. */
private static Map<String,String>map(ConfigProvider provider,String key,String separator){Map<String,String>res=new LinkedHashMap<>();Arrays.stream(provider.getValue(key,String.class).orElse("").split(separator)).map(String::trim).filter(entry->!entry.isEmpty()).forEach(entry->{var parts=entry.split("=",2);if(parts.length!=2||parts[0].isBlank()){throw new GlueException("Invalid value for "+key+", expected 'key=value' but found: "+entry);}res.put(parts[0].trim(),parts[1].trim());});return res;}

}
