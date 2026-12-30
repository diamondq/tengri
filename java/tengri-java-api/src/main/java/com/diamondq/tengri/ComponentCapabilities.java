package com.diamondq.tengri;

import com.diamondq.tengri.shim.CapabilityValue;
import com.diamondq.tengri.shim.ComponentFailedException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Asks an instance for the capabilities of its instance (JH-D36, EO-D33 point 1, JH-D43, JE-D4 point 3). The shims that
 * run an instance in the JVM use this one helper, in place of a routine of their own.
 */
public final class ComponentCapabilities {

  private ComponentCapabilities() {
  }

  /**
   * Asks the instance for its own capability values when it implements {@link TengriCapabilityReporter} (JH-D43). The
   * record class is found from the contract that the instance implements (the class named {@code <Contract>Capabilities},
   * JH-D43); it is built from the passed values with {@code fromValues}, given to {@code reported}, and the answer is
   * converted with {@code toValues}. The answer replaces the whole set. With no answer (null), or when the instance does
   * not implement the interface, the passed values stand. For the start of a child (EO-D36 point 4), the passed values
   * are those of its parent.
   *
   * @param componentId the component id, for an error (the class name for a child)
   * @param object the real instance
   * @param passed the values to pass: the described values, or the values of the parent of a child
   * @return the values of the instance, in a new map
   * @throws ComponentFailedException when the passed values do not fit the typed record, or the call fails (EO-D30)
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  public static Map<String, CapabilityValue> ask(String componentId, Object object, Map<String, CapabilityValue> passed)
    throws ComponentFailedException {
    Map<String, CapabilityValue> described = new LinkedHashMap<>(passed);
    if (!(object instanceof TengriCapabilityReporter reporter)) return described;
    Class<?> record = recordOf(object.getClass());
    if (record == null) throw new ComponentFailedException(componentId,
      "The capabilities of the instance cannot be asked: its contract has no typed record of capabilities");
    try {
      Object typed;
      try {
        typed = record.getMethod("fromValues", Map.class).invoke(null, new LinkedHashMap<>(described));
      }
      catch (InvocationTargetException ex) {
        // ES-D25 point 3: the values break a rule of the contract, or do not fit the typed record
        throw new ComponentFailedException(componentId, "The capability values do not fit the contract: " + ex.getCause()
          .getMessage());
      }
      Object answer = reporter.reported(typed);
      if (answer == null) return described;
      if (!record.isInstance(answer)) throw new ComponentFailedException(componentId,
        "The capabilities of the instance are not of the type " + record.getName() + ": " + answer.getClass().getName());
      Object values = record.getMethod("toValues").invoke(answer);
      Map<String, CapabilityValue> result = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : ((Map<?, ?>) values).entrySet())
        result.put((String) e.getKey(), (CapabilityValue) e.getValue());
      return result;
    }
    catch (InvocationTargetException ex) {
      // toValues failed: the answer breaks a rule of the contract
      throw new ComponentFailedException(componentId, "The capabilities of the instance do not fit the contract: " + ex
        .getCause());
    }
    catch (ComponentFailedException ex) {
      throw ex;
    }
    catch (Exception ex) {
      throw new ComponentFailedException(componentId, "The capabilities of the instance failed: " + ex);
    }
  }

  /**
   * Checks the capability values of a descriptor against the typed record of the contract (ES-D25 point 3): the
   * record of the interface class is made from the values, so that its rules are checked, and a missing value or a
   * broken rule is the reason that comes back.
   *
   * @param iface the contract class, or null when it is not known here
   * @param values the capability values of the descriptor
   * @return the reason that the values are refused, or null when they hold, are empty, or the contract has no typed
   *         record
   */
  public static String check(Class<?> iface, Map<String, CapabilityValue> values) {
    // a descriptor with no capability values is not checked: it declares none, so no rule can be broken by it
    if (iface == null || values == null || values.isEmpty()) return null;
    Class<?> record = typedRecord(iface);
    if (record == null) return null;
    try {
      record.getMethod("fromValues", Map.class).invoke(null, new LinkedHashMap<>(values));
      return null;
    }
    catch (InvocationTargetException ex) {
      return String.valueOf(ex.getCause().getMessage());
    }
    catch (ReflectiveOperationException | RuntimeException ex) {
      return ex.toString();
    }
  }

  /** Finds the typed record of the capabilities from the contracts that a class implements, or null. */
  private static Class<?> recordOf(Class<?> type) {
    Set<Class<?>> interfaces = new LinkedHashSet<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass())
      collect(c, interfaces);
    for (Class<?> iface : interfaces) {
      Class<?> record = typedRecord(iface);
      if (record != null) return record;
    }
    return null;
  }

  private static void collect(Class<?> type, Set<Class<?>> into) {
    for (Class<?> iface : type.getInterfaces()) {
      if (iface == TengriCapabilityReporter.class || iface.getName().startsWith("java.")) continue;
      if (into.add(iface)) collect(iface, into);
    }
  }

  /**
   * Finds the typed record of the capabilities of a contract: the class of the interface name with the suffix
   * {@code Capabilities} (the file that the schema generator writes), or a class declared inside the contract.
   */
  private static Class<?> typedRecord(Class<?> iface) {
    try {
      Class<?> named = Class.forName(iface.getName() + "Capabilities", false, iface.getClassLoader());
      if (hasValues(named)) return named;
    }
    catch (ClassNotFoundException | LinkageError ex) {
      // not there
    }
    for (Class<?> nested : iface.getDeclaredClasses())
      if (hasValues(nested)) return nested;
    return null;
  }

  /** True for the typed record of capabilities that the schema generator writes (JH-D43): it has {@code fromValues}. */
  private static boolean hasValues(Class<?> type) {
    try {
      Method m = type.getMethod("fromValues", Map.class);
      return Modifier.isStatic(m.getModifiers()) && type.getMethod("toValues") != null;
    }
    catch (NoSuchMethodException ex) {
      return false;
    }
  }
}
