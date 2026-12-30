package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.ContractMethod;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Map;

/**
 * The checks of the nested bindings of a component file that the shim makes when it loads the file (EH-D9): a file that
 * breaks them is skipped with a logged warning. A {@code release} has one form, {@code {request, ok}}, and a method of
 * a nested binding whose method in the contract has a parameter named {@code handle} is refused, so that no value is
 * shadowed ({@code {handle}} always stands for the handle).
 */
final class BindingCheck {

  private BindingCheck() {
  }

  /**
   * Checks the nested bindings of the {@code methods} of a binding, at any depth.
   *
   * @param binding the {@code binding} map of the component file
   * @param iface the Java interface of the component, or null when it is not known (the parameters are then not checked)
   * @throws IllegalArgumentException with the reason, when a nested binding is not right
   */
  static void check(Map<?, ?> binding, Class<?> iface) {
    checkMethods(binding.get("methods"), iface, false);
  }

  private static void checkMethods(Object methods, Class<?> iface, boolean nested) {
    if (!(methods instanceof Map<?, ?> map)) return;
    for (Map.Entry<?, ?> e : map.entrySet()) {
      String name = String.valueOf(e.getKey());
      if (!(e.getValue() instanceof Map<?, ?> method)) continue;
      if (nested && iface != null && hasHandleParameter(iface, name)) throw new IllegalArgumentException(
        "the method '" + name + "' of a nested binding has a parameter named 'handle' in the contract (EH-D9 point 2)");
      if (method.get("response") instanceof Map<?, ?> response && response.get("binding") instanceof Map<?, ?> binding) {
        checkRelease(name, binding.get("release"));
        checkMethods(binding.get("methods"), iface, true);
      }
    }
  }

  private static void checkRelease(String method, Object release) {
    if (release == null) return;
    if (!(release instanceof Map<?, ?> map) || !(map.get("request") instanceof Map<?, ?>)) throw new IllegalArgumentException(
      "the release of the method '" + method + "' is not of the form {request, ok} (EH-D9 point 1)");
  }

  private static boolean hasHandleParameter(Class<?> iface, String schemaName) {
    for (Method m : iface.getMethods()) {
      ContractMethod annotation = m.getAnnotation(ContractMethod.class);
      if (!(annotation == null ? m.getName() : annotation.value()).equals(schemaName)) continue;
      for (Parameter p : m.getParameters())
        if (p.isNamePresent() && p.getName().equals("handle")) return true;
    }
    return false;
  }
}
