package io.javaoperatorsdk.operator.glue;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.smallrye.config.FallbackConfigSourceInterceptor;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

/**
 * Loads the configuration from system properties and environment variables. Property names of the
 * Quarkus based versions of the operator are still supported as a fallback.
 */
public class ConfigLoader {

  private static final Logger log = LoggerFactory.getLogger(ConfigLoader.class);

  static final String PREFIX = "glue.operator";
  private static final String LEGACY_PREFIX = "quarkus.operator-sdk";
  private static final int OVERRIDES_ORDINAL = 1000;

  private ConfigLoader() {}

  public static ControllerConfig load() {
    return load(Map.of());
  }

  /** @param overrides properties with precedence over all the other sources */
  public static ControllerConfig load(Map<String, String> overrides) {
    return load(new PropertiesConfigSource(overrides, "overrides", OVERRIDES_ORDINAL));
  }

  static ControllerConfig load(ConfigSource additionalSource) {
    SmallRyeConfig config = new SmallRyeConfigBuilder()
        .addDefaultInterceptors()
        .addDefaultSources()
        .withSources(additionalSource)
        .withInterceptors(new FallbackConfigSourceInterceptor(ConfigLoader::legacyName))
        .withConverter(Duration.class, 200, new DurationConverter())
        .withMapping(ControllerConfig.class)
        // the prefix is also matched by unrelated environment variables, like the ones that
        // Kubernetes injects for services
        .withMappingIgnore(PREFIX + ".**")
        .build();
    warnAboutLegacyNames(config);
    return config.getConfigMapping(ControllerConfig.class);
  }

  static String legacyName(String name) {
    if (name.equals(PREFIX + ".health-port")) {
      return "quarkus.http.port";
    }
    return name.startsWith(PREFIX + ".") ? LEGACY_PREFIX + name.substring(PREFIX.length()) : name;
  }

  private static void warnAboutLegacyNames(SmallRyeConfig config) {
    var names = legacyNames(config.getConfigSources());
    if (!names.isEmpty()) {
      log.warn("Quarkus based configuration found: {}. The operator does not use Quarkus anymore. "
          + "Properties that have an equivalent under '{}' are still applied but deprecated, "
          + "others are ignored. See the reference documentation.", names, PREFIX);
    }
  }

  // Reads the sources directly, since the names listed by the config contain also the ones
  // generated for the fallback
  static Set<String> legacyNames(Iterable<ConfigSource> sources) {
    var names = new TreeSet<String>();
    for (var source : sources) {
      for (var name : source.getPropertyNames()) {
        // the same property might be present both in dotted and environment variable format
        var normalized = name.replaceAll("[^A-Za-z0-9]", "_").toUpperCase(Locale.ROOT);
        if (normalized.startsWith("QUARKUS_")) {
          names.add(normalized);
        }
      }
    }
    return names;
  }

  /**
   * Supports the simplified format next to the ISO-8601 one: a plain number means seconds, and the
   * leading 'PT' or 'P' can be omitted, like '500ms', '10s', '2m' or '1d'.
   */
  static class DurationConverter implements Converter<Duration> {

    @Override
    public Duration convert(String value) {
      var duration = value.trim().toLowerCase(Locale.ROOT);
      if (duration.isEmpty()) {
        return null;
      }
      try {
        if (duration.matches("\\d+")) {
          return Duration.ofSeconds(Long.parseLong(duration));
        }
        if (duration.matches("\\d+ms")) {
          return Duration.ofMillis(Long.parseLong(duration.substring(0, duration.length() - 2)));
        }
        if (Character.isDigit(duration.charAt(0))) {
          return Duration.parse((duration.endsWith("d") ? "P" : "PT") + duration);
        }
        return Duration.parse(duration);
      } catch (RuntimeException e) {
        throw new IllegalArgumentException("Invalid duration: " + value, e);
      }
    }
  }

}
