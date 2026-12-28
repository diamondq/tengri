package com.diamondq.tengri.shim.process;

import com.diamondq.tengri.TengriException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.function.Supplier;

/**
 * The proxy that {@code resolve} returns for a service instance (JX-D8 point 3): the object of the {@code javaInterface}
 * of the file, whose one method, {@code endpoints()}, returns the {@code exports} of the instance with their
 * placeholders filled (EX-D4 point 2, JX-D4).
 */
final class ServiceProxy
  implements InvocationHandler {

  private final String mPluginId;

  private final Class<?> mInterface;

  private final Supplier<ServiceProcess> mProcess;

  /**
   * @param pluginId the plugin id
   * @param iface the Service class that the host generated
   * @param process gives the process of the instance, and raises {@link ProcessShimFailureException} when the
   *   instance is stopped
   */
  ServiceProxy(String pluginId, Class<?> iface, Supplier<ServiceProcess> process) {
    mPluginId = pluginId;
    mInterface = iface;
    mProcess = process;
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) {
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "toString" -> "ServicePlugin[" + mPluginId + ", " + mInterface.getSimpleName() + "]";
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> throw new UnsupportedOperationException(method.getName());
      };
    }
    if (!BindingCheck.schemaName(method).equals("endpoints") || method.getParameterCount() != 0) throw new TengriException(
      "The service plugin '" + mPluginId + "' has no method '" + method.getName() + "'");
    return new LinkedHashMap<>(mProcess.get().endpoints());
  }
}
