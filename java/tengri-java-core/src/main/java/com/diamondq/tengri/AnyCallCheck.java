package com.diamondq.tengri;

import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.AbstractSet;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The tag check of the {@code any} parameters and results of a call (JH-D35 point 2). A shim runs it on the arguments
 * before it passes them to a plugin, and on the result before it gives it to the caller, so that a plugin behaves the
 * same wherever it runs (EO-D3): the embedded and JAR shims on a direct call, and the HTTP and process shims also when
 * they write and read the envelope.
 *
 * <p>
 * The check reads the declared types of the Java method, which the generator wrote (JH-D32: {@code any} is
 * {@link Object}). It walks a value by its declared type: an {@link Object} is an {@code any} and is checked with
 * {@link TengriAny#tag}, an {@link Optional}, a {@link List}, a {@link Map} and a record are walked into, and any other
 * type holds no {@code any}. A null is allowed only where the declared type is marked {@code @Nullable} or is an
 * optional. A record or an enum is one that the interface declares when it is in the package of the method's interface,
 * which is where the generator writes them.
 * </p>
 */
public final class AnyCallCheck {

  private AnyCallCheck() {
  }

  /**
   * Checks the {@code any} parts of the arguments of a call.
   *
   * @param method the method of the plugin interface, which gives the declared types
   * @param arguments the arguments, or null for a method with none
   * @throws TengriInvalidCallException if an {@code any} holds a value that is not an allowed type
   */
  public static void arguments(Method method, @Nullable Object @Nullable [] arguments) {
    if (arguments == null)
      return;
    AnnotatedType[] types = method.getAnnotatedParameterTypes();
    Set<Class<?>> declared = declared(method);
    for (int i = 0; i < types.length && i < arguments.length; i++)
      walk(types[i], arguments[i], declared, "the argument " + (i + 1) + " of " + method.getName(), false);
  }

  /**
   * Checks the {@code any} parts of the result of a call.
   *
   * @param method the method of the plugin interface, which gives the declared type
   * @param result the result
   * @throws TengriInvalidCallException if an {@code any} holds a value that is not an allowed type
   */
  public static void result(Method method, @Nullable Object result) {
    if (method.getReturnType() == void.class)
      return;
    walk(method.getAnnotatedReturnType(), result, declared(method), "the result of " + method.getName(), false);
  }

  /**
   * Checks the {@code any} parts of a result that a shim has read from the envelope (JH-D35 point 2). The envelope
   * gave each {@code any} with its tag, and the shim checked the value against the tag as it read it (a map keyed by
   * an enum is allowed there, which the direct-call check of {@link #result} refuses), so only the absence of an
   * {@code any} that is not nullable is left to check here.
   *
   * @param method the method of the plugin interface, which gives the declared type
   * @param result the result as the shim read it
   * @throws TengriInvalidCallException if an {@code any} that is not nullable is null
   */
  public static void resultRead(Method method, @Nullable Object result) {
    if (method.getReturnType() == void.class)
      return;
    walk(method.getAnnotatedReturnType(), result, declared(method), "the result of " + method.getName(), true);
  }

  /**
   * Tells whether a plugin interface has a method with an {@code any} in a parameter or in the result (JH-D35 point 2),
   * also inside a list, a map, an optional or a record. A shim proxies an interface that has one, so that the call is
   * checked, and gives the real object to an interface that has none.
   *
   * @param pluginInterface a plugin interface
   * @return whether a method of it has an {@code any} in its declared types
   */
  public static boolean hasAny(Class<?> pluginInterface) {
    if (pluginInterface == null || !pluginInterface.isInterface())
      return false;
    for (Method method : pluginInterface.getMethods()) {
      if (java.lang.reflect.Modifier.isStatic(method.getModifiers()))
        continue;
      for (AnnotatedType parameter : method.getAnnotatedParameterTypes())
        if (containsAny(parameter.getType(), new java.util.HashSet<>()))
          return true;
      if (method.getReturnType() != void.class && containsAny(method.getAnnotatedReturnType().getType(),
        new java.util.HashSet<>()))
        return true;
    }
    return false;
  }

  private static boolean containsAny(java.lang.reflect.Type type, Set<Class<?>> seen) {
    if (type instanceof ParameterizedType parameterized) {
      for (java.lang.reflect.Type argument : parameterized.getActualTypeArguments())
        if (containsAny(argument, seen))
          return true;
      return false;
    }
    if (!(type instanceof Class<?> raw))
      return false;
    if (raw == Object.class)
      return true;
    if (raw.isRecord() && seen.add(raw)) {
      for (RecordComponent component : raw.getRecordComponents())
        if (containsAny(component.getGenericType(), seen))
          return true;
    }
    return false;
  }

  private static Set<Class<?>> declared(Method method) {
    return declaredIn(method.getDeclaringClass());
  }

  /**
   * @param type a generated class of an interface
   * @return the records and enums that the interface declares, which are those in the package of the class
   */
  static Set<Class<?>> declaredIn(Class<?> type) {
    return new SamePackage(type);
  }

  private static void walk(AnnotatedType annotated, @Nullable Object value, Set<Class<?>> declared, String where,
    boolean read) {
    java.lang.reflect.Type type = annotated.getType();
    Class<?> raw = type instanceof ParameterizedType p ? (Class<?>) p.getRawType()
      : type instanceof Class<?> c ? c : null;
    if (raw == null)
      return;
    if (raw == Optional.class) {
      if (value == null)
        return;
      if (!(value instanceof Optional<?> optional) || optional.isEmpty())
        return;
      AnnotatedType inner = typeArgument(annotated, 0);
      if (inner != null)
        walk(inner, optional.get(), declared, where, read);
      return;
    }
    if (raw == Object.class) {
      if (value == null && annotated.isAnnotationPresent(Nullable.class))
        return;
      if (read && value != null)
        return;
      try {
        TengriAny.tag(value, declared);
      }
      catch (TengriInvalidCallException e) {
        throw new TengriInvalidCallException("In " + where + ": " + e.getMessage());
      }
      return;
    }
    if (value == null)
      return;
    if (raw == List.class && value instanceof List<?> list) {
      AnnotatedType element = typeArgument(annotated, 0);
      if (element != null)
        for (Object item : list)
          walk(element, item, declared, where, read);
      return;
    }
    if (raw == Map.class && value instanceof Map<?, ?> map) {
      AnnotatedType element = typeArgument(annotated, 1);
      if (element != null)
        for (Object item : map.values())
          walk(element, item, declared, where, read);
      return;
    }
    if (raw.isRecord() && raw.isInstance(value)) {
      for (RecordComponent component : value.getClass().getRecordComponents()) {
        Object field;
        try {
          component.getAccessor().setAccessible(true);
          field = component.getAccessor().invoke(value);
        }
        catch (ReflectiveOperationException e) {
          throw new IllegalStateException("A record cannot be read for the check of an any: " + e.getMessage(), e);
        }
        walk(component.getAnnotatedType(), field, declared, where, read);
      }
    }
  }

  private static @Nullable AnnotatedType typeArgument(AnnotatedType annotated, int index) {
    if (annotated instanceof AnnotatedParameterizedType parameterized) {
      AnnotatedType[] arguments = parameterized.getAnnotatedActualTypeArguments();
      if (index < arguments.length)
        return arguments[index];
    }
    return null;
  }

  /** The records and enums of one package, or nested in the interface: the classes that the generator wrote for it. */
  private static final class SamePackage
    extends AbstractSet<Class<?>> {

    private final Class<?> owner;

    SamePackage(Class<?> owner) {
      this.owner = owner;
    }

    @Override
    public boolean contains(@Nullable Object candidate) {
      return candidate instanceof Class<?> type && (type.isRecord() || type.isEnum())
        && (type.getPackageName().equals(owner.getPackageName()) || type.getEnclosingClass() == owner);
    }

    @Override
    public Iterator<Class<?>> iterator() {
      return Collections.emptyIterator();
    }

    @Override
    public int size() {
      return 0;
    }
  }
}
