package com.diamondq.tengri;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a contract that has a method which returns an instance of the contract itself, written
 * {@code instance(Name)} in the schema (ES-D20, JH-D31 point 1). The schema generator writes it on such a contract.
 *
 * <p>
 * The in-JVM shims put the {@link TengriProxy} around the instance of every contract (JH-D41). The proxy converts a
 * known component that crosses it into its proxy for every contract, marked or not (EO-D34 point 3, JH-D49 point 1); the
 * mark stays for the schema generator and the shims (JH-D49 point 4).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ReturnsInstance {
}
