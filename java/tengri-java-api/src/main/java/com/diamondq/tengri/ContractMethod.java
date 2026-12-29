package com.diamondq.tengri;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Gives a method of a Java plugin interface its schema name (JH-D30, ES-D19), such as
 * {@code @ContractMethod("renderWithVoice")}. The generated interface names a method by its {@code as:}, so two methods
 * may share a Java name (overloads), and the schema name is the identity of the method wherever it crosses a boundary.
 * The schema generator writes it on every method that it generates, and a proxy of a remote shim reads it to find the
 * binding of the method. A method with no annotation uses its Java name, so code that was generated before still works.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ContractMethod {

  /**
   * @return the name of the method in the YAML interface schema
   */
  String value();
}
