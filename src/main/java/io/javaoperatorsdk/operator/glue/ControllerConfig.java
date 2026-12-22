package io.javaoperatorsdk.operator.glue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;

/**
 * Configuration of the operator, see {@link ConfigLoader} for how it is populated.
 *
 * <p>
 * Do not use default values on the properties which have a legacy name (see
 * {@link ConfigLoader#legacyName(String)}), since a default would take precedence over the value
 * set using the legacy name.
 */
@ConfigMapping(prefix = ConfigLoader.PREFIX)
public interface ControllerConfig {

  Map<String, String> glueOperatorManagedGlueLabel();

  Map<String, String> resourceLabelSelector();

  Controllers controllers();

  /** Namespaces to watch for the controllers that do not define their own. */
  Optional<List<String>> namespaces();

  Optional<Integer> concurrentReconciliationThreads();

  Optional<Integer> concurrentWorkflowThreads();

  Optional<Duration> terminationTimeout();

  Optional<Duration> cacheSyncTimeout();

  /** Port of the health probe endpoints. */
  Optional<Integer> healthPort();

  // explicit methods instead of a map, so the names are not ambiguous in environment variables
  interface Controllers {

    Controller glue();

    Controller glueOperator();
  }

  interface Controller {

    Optional<List<String>> namespaces();

    Optional<String> selector();

    Optional<String> shardSelector();

    Optional<String> finalizer();

    Optional<Duration> maxReconciliationInterval();

    Retry retry();
  }

  interface Retry {

    Optional<Integer> maxAttempts();

    Interval interval();
  }

  /** Intervals are in milliseconds. */
  interface Interval {

    Optional<Long> initial();

    Optional<Double> multiplier();

    Optional<Long> max();
  }

}
