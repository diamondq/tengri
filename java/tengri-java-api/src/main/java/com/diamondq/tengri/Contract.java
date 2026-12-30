package com.diamondq.tengri;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Gives a Java contract its YAML contract id (JH-D20, EO-D18, ES-D6), such as
 * {@code @Contract("com.diamondq.tengri.test.Greeter")}, the full id of ES-D30 (the namespace, the contract name in lower case and the name). The id does not depend on the Java name or package of the contract. The schema
 * generator writes it on each contract that it generates, and the host matches the contract id of a component to the
 * value of this annotation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Contract {

  /**
   * @return the contract id, as the YAML contract schema (and the component descriptor) names it
   */
  String value();
}
