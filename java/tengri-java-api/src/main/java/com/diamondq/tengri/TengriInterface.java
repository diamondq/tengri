package com.diamondq.tengri;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Gives a Java plugin interface its YAML interface id (JH-D20, EO-D18, ES-D6), such as
 * {@code @TengriInterface("Greeter")}. The id does not depend on the Java name or package of the interface. The schema
 * generator writes it on each interface that it generates, and the host matches the interface id of a plugin to the
 * value of this annotation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TengriInterface {

  /**
   * @return the interface id, as the YAML interface schema (and the plugin descriptor) names it
   */
  String value();
}
