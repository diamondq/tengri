package com.diamondq.tengri;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a plugin interface that has a method which returns a plugin of the interface itself, written
 * {@code plugin(Name)} in the schema (ES-D20, JH-D31 point 1). The schema generator writes it on such an interface.
 *
 * <p>
 * The in-JVM shims put the {@link TengriProxy} around the plugin object of a marked interface, so that a plugin which a
 * method returns becomes a child instance (EO-D25). They hand the host the real object for an interface that is not
 * marked.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TengriReturnsPlugin {
}
