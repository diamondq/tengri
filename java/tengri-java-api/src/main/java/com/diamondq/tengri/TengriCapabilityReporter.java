package com.diamondq.tengri;

/**
 * An instance that reports its own capabilities (JH-D43 point 1, EO-D33 point 1).
 *
 * <p>
 * An instance may implement this interface next to its contract. A shim that runs the instance in the JVM then calls
 * {@link #reported(Object)} after {@code start} (before {@code start} returns), after {@code restart} and after
 * {@code reconfigure}, with the described values (those of the parent for a child). The answer replaces the whole set
 * of the capabilities that the contract declares. A null answer leaves the described values, and a failure fails the
 * call with {@code ComponentFailed} (EO-D30). An instance that does not implement the interface has the described
 * values.
 *
 * <p>
 * The interface is not a contract and has no schema. The contract of a component has no method for the report
 * (EO-D33 point 4).
 *
 * @param <C> the typed record of the capabilities of the contract, as the schema generator writes it (the class named
 *   {@code <Contract>Capabilities}, ES-D28)
 */
public interface TengriCapabilityReporter<C> {

  /**
   * Gives the capabilities of this instance.
   *
   * @param described the described values (JH-D43)
   * @return the values of this instance, or null when the described values stand
   * @throws Exception when the instance cannot report; the call that asked fails (EO-D30)
   */
  C reported(C described) throws Exception;
}
