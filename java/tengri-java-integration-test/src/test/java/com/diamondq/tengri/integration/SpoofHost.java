package com.diamondq.tengri.integration;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.Tengri;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * A host that breaks a rule of the host, to prove that a check of the conformance test (JH-D67) fails when it is broken: it
 * wraps a real host, and the methods of the finder of one contract that are named in a map run the given code in place of
 * the host.
 */
final class SpoofHost {

  /** Runs in place of a method of the finder: gets the real finder and the arguments. */
  interface Override
    extends BiFunction<ComponentFinder<Object>, Object[], Object> {
  }

  private SpoofHost() {
  }

  /**
   * @param real the real host
   * @param contract the contract whose finder is changed
   * @param overrides the finder methods to replace, by name
   * @return the host that gives the changed finder
   */
  @SuppressWarnings("unchecked")
  static Tengri over(Tengri real, Class<?> contract, Map<String, Override> overrides) {
    return (Tengri) Proxy.newProxyInstance(Tengri.class.getClassLoader(), new Class<?>[] {Tengri.class},
      (self, method, args) -> {
        if (method.getName().equals("finder") && args != null && args[0] == contract) {
          ComponentFinder<Object> finder = real.finder((Class<Object>) contract);
          return Proxy.newProxyInstance(ComponentFinder.class.getClassLoader(), new Class<?>[] {ComponentFinder.class},
            (s, m, a) -> {
              Override override = overrides.get(m.getName());
              return override != null ? override.apply(finder, a) : call(finder, m, a);
            });
        }
        return call(real, method, args);
      });
  }

  private static Object call(Object target, Method method, Object[] args) throws Throwable {
    try {
      return method.invoke(target, args);
    }
    catch (InvocationTargetException e) {
      throw e.getCause();
    }
  }
}
