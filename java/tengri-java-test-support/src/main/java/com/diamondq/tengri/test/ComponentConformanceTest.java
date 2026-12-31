package com.diamondq.tengri.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.diamondq.tengri.ComponentFinder;
import com.diamondq.tengri.EmbeddedComponent;
import com.diamondq.tengri.InstanceEntry;
import com.diamondq.tengri.StartPolicy;
import com.diamondq.tengri.Tengri;
import com.diamondq.tengri.TengriCapabilityReporter;
import com.diamondq.tengri.TengriException;
import com.diamondq.tengri.TengriHandle;
import com.diamondq.tengri.TengriHandleAware;
import com.diamondq.tengri.TengriInvalidCallException;
import com.diamondq.tengri.TengriReconfigurable;
import com.diamondq.tengri.common.ConfigEntryDescription;
import com.diamondq.tengri.shim.ComponentConfig;
import com.diamondq.tengri.shim.ComponentFailedException;
import com.diamondq.tengri.shim.ConfigInvalidException;
import com.diamondq.tengri.shim.InstanceNotFoundException;
import com.diamondq.tengri.shim.ShimConfig;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * A JUnit 5 base class that runs the checks that hold for every component (JH-D67 point 3). A component author subclasses
 * it with the contract, a factory and a valid config, and adds the tests of their own contract. Each check makes its own
 * host with {@link Tengri#builder()}, so the implementation ({@code tengri-java-impl}) must be on the test class path
 * (JH-D67 point 1, JH-D37).
 *
 * <p>
 * The checks, which are the public test methods of this class:
 * <ul>
 * <li>{@link #badConfigIsConfigInvalid()}: a bad config is {@code ConfigInvalid} (JH-D18);
 * <li>{@link #proxyAndInstanceIdStayAcrossRestart()} and {@link #proxyAndInstanceIdStayAcrossReconfigure()}: the proxy and
 * the instance id stay (JH-D41);
 * <li>{@link #restartWorksWithARunningCall()}: {@code restart} works with a call that is running (EO-D44);
 * <li>{@link #failedRestartRemovesTheInstance()}: a {@code restart} that fails after the old object is closed removes the
 * instance (JH-D69);
 * <li>{@link #callAfterStopFails()}: a call after {@code stop} fails (EO-D34 point 4);
 * <li>{@link #handleStopsOnlyWhatItStarted()}: a component that has a handle stops only what it started (EO-D41);
 * <li>{@link #dependencyGivesTheProxyOfADeclaredEntry()}: {@code dependency} of the handle gives the proxy of a declared
 * {@code instance} entry (JH-D68, JH-D70).
 * </ul>
 * A check that needs something that the subclass does not give (a running call, a dependency, a component that takes a
 * handle) is skipped with a JUnit assumption, not passed.
 *
 * @param <T> the contract interface of the component
 */
public abstract class ComponentConformanceTest<T> {

  private static final long WAIT_MILLIS = 3000;

  /**
   * A call that runs for as long as the test wants, for {@link #runningCall()}.
   *
   * @param <T> the contract
   */
  public interface RunningCall<T> {

    /**
     * Makes a call on the instance that stays running until {@link #release()}. It runs on a thread of the check.
     *
     * @param instance the proxy of the instance
     * @throws Exception when the call fails
     */
    void call(T instance) throws Exception;

    /**
     * Waits until the call is running inside the component.
     *
     * @param timeoutMillis the longest wait
     * @return true when the call is running
     * @throws InterruptedException when interrupted
     */
    boolean awaitStarted(long timeoutMillis) throws InterruptedException;

    /** Lets the running call end. */
    void release();
  }

  /**
   * A declared {@code instance} entry of the component and a provider for it, for {@link #dependency()}.
   *
   * @param entry the name of the {@code instance} entry that {@link #entries()} declares
   * @param contract the contract of the entry
   * @param provider a component of that contract, which the check registers in the host
   */
  public record Dependency(String entry, Class<?> contract, EmbeddedComponent provider) {
  }

  /** What one check holds: its host, the finder of the component, and the handle that the component was given. */
  private final class Run
    implements AutoCloseable {

    final AtomicBoolean failCreates = new AtomicBoolean();

    final AtomicReference<TengriHandle> handle = new AtomicReference<>();

    final Tengri host;

    final ComponentFinder<T> finder;

    final String filter = "(componentId=" + componentId() + ")";

    Run() {
      List<EmbeddedComponent> extra = new ArrayList<>();
      Dependency dependency = dependency();
      if (dependency != null) extra.add(dependency.provider());
      host = open(this::made, extra);
      finder = host.finder(contract());
    }

    private Object made(ComponentConfig config) {
      if (failCreates.get()) throw new IllegalStateException("ComponentConformanceTest: the factory is told to fail");
      T object;
      try {
        object = create(config);
      }
      catch (RuntimeException e) {
        throw e;
      }
      catch (Exception e) {
        throw new IllegalStateException("The factory of the component failed", e);
      }
      return object instanceof TengriHandleAware ? capturing(object) : object;
    }

    /** Puts a proxy around an object that takes a handle, which records the handle that {@code attach} gets. */
    private Object capturing(T object) {
      Set<Class<?>> types = new LinkedHashSet<>();
      types.add(contract());
      types.add(TengriHandleAware.class);
      if (object instanceof AutoCloseable) types.add(AutoCloseable.class);
      if (object instanceof TengriReconfigurable) types.add(TengriReconfigurable.class);
      if (object instanceof TengriCapabilityReporter<?>) types.add(TengriCapabilityReporter.class);
      return Proxy.newProxyInstance(contract().getClassLoader(), types.toArray(new Class<?>[0]), (self, method, args) -> {
        if (method.getDeclaringClass() == Object.class) {
          return switch (method.getName()) {
            case "equals" -> self == args[0];
            case "hashCode" -> System.identityHashCode(self);
            default -> object.toString();
          };
        }
        if (method.getDeclaringClass() == TengriHandleAware.class) handle.set((TengriHandle) args[0]);
        try {
          return method.invoke(object, args);
        }
        catch (InvocationTargetException e) {
          throw e.getCause();
        }
      });
    }

    InstanceEntry<T> start() {
      return finder.acquire(filter, StartPolicy.ALWAYS, validConfig())
        .orElseThrow(() -> new AssertionError("The host did not start the component " + componentId()));
    }

    InstanceEntry<T> only() {
      List<InstanceEntry<T>> found = finder.find(filter);
      assertEquals(1, found.size(), "one instance of the component runs");
      return found.get(0);
    }

    @Override
    public void close() {
      host.close();
    }
  }

  /**
   * The contract interface of the component.
   *
   * @return the generated interface, which carries the contract annotation
   */
  protected abstract Class<T> contract();

  /**
   * Makes the object of an instance, as the factory of an embedded component does. It may implement
   * {@link TengriHandleAware}, {@link TengriReconfigurable}, {@link TengriCapabilityReporter} and {@link AutoCloseable}.
   *
   * @param config the config of the instance
   * @return the object, which implements the contract
   * @throws Exception when it cannot be made
   */
  protected abstract T create(ComponentConfig config) throws Exception;

  /**
   * A config that the component accepts, which all the checks start it with.
   *
   * @return the config
   */
  protected abstract ComponentConfig validConfig();

  /**
   * Makes one call that works on a running instance, with any method of the contract.
   *
   * @param instance the proxy of the instance
   * @throws Exception when the call fails
   */
  protected abstract void call(T instance) throws Exception;

  /**
   * The id of the component in the host.
   *
   * @return the id, {@code component-under-test} by default
   */
  protected String componentId() {
    return "component-under-test";
  }

  /**
   * The config entries that the component declares (EO-D15 point 4), which the host checks a config against (JH-D18).
   *
   * @return the entries, none by default
   */
  protected List<ConfigEntryDescription> entries() {
    return List.of();
  }

  /**
   * A config that the host must refuse as {@code ConfigInvalid}: it lacks a required entry that {@link #entries()}
   * declares, or gives a value that does not fit the kind of an entry.
   *
   * @return the config, an empty one by default
   */
  protected ComponentConfig invalidConfig() {
    return new ComponentConfig(Map.of());
  }

  /**
   * A call that stays running until the check releases it, for {@link #restartWorksWithARunningCall()}.
   *
   * @return a new running call, or null (the default) when the component has no such call
   */
  protected RunningCall<T> runningCall() {
    return null;
  }

  /**
   * An {@code instance} entry of the component and a provider for it, for {@link #dependencyGivesTheProxyOfADeclaredEntry()}.
   * {@link #entries()} must declare the entry.
   *
   * @return the dependency, or null (the default) when the component declares none
   */
  protected Dependency dependency() {
    return null;
  }

  /**
   * Whether {@link #open} registers {@link #create} as the factory of the component. A subclass that registers the
   * component another way (a component JAR, for example) returns false, and the checks that need the factory are skipped.
   *
   * @return true by default
   */
  protected boolean usesFactory() {
    return true;
  }

  /**
   * Makes the host of a check: a {@link Tengri} object with the component registered as an embedded component. A subclass
   * may register the component another way, and then returns false from {@link #usesFactory()}.
   *
   * @param factory the factory to register, which wraps {@link #create}
   * @param extra further components that the check needs, to register in the host
   * @return the host
   */
  protected Tengri open(Function<ComponentConfig, Object> factory, List<EmbeddedComponent> extra) {
    Path jarFolder;
    try {
      // the host needs a folder for its JAR shim, which finds no component in an empty one
      jarFolder = Files.createTempDirectory("tengri-conformance");
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    jarFolder.toFile().deleteOnExit();
    Tengri.Builder builder = Tengri.builder().jarShimConfig(new ShimConfig(Map.of("folder", jarFolder.toString())))
      .embeddedComponent(EmbeddedComponent.of(componentId(), contract(), null, entries(), false, true, factory));
    for (EmbeddedComponent component : extra)
      builder.embeddedComponent(component);
    return builder.build();
  }

  /** A bad config is {@code ConfigInvalid}, and no instance is started (JH-D18). */
  @Test
  public void badConfigIsConfigInvalid() {
    try (Run run = new Run()) {
      run.start();
      TengriException e = assertThrows(TengriException.class,
        () -> run.finder.acquire(run.filter, StartPolicy.ALWAYS, invalidConfig()), "a bad config is refused");
      assertInstanceOf(ConfigInvalidException.class, e.getCause(), "the cause is ConfigInvalid");
      assertEquals(1, run.finder.find(run.filter).size(), "the refused config started no instance");
    }
  }

  /** The proxy and the instance id stay across {@code restart} (JH-D41). */
  @Test
  public void proxyAndInstanceIdStayAcrossRestart() throws Exception {
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      run.finder.restart(entry);
      sameAfter(run, entry);
    }
  }

  /** The proxy and the instance id stay across {@code reconfigure} (JH-D41). */
  @Test
  public void proxyAndInstanceIdStayAcrossReconfigure() throws Exception {
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      run.finder.reconfigure(entry, validConfig());
      sameAfter(run, entry);
    }
  }

  private void sameAfter(Run run, InstanceEntry<T> before) throws Exception {
    InstanceEntry<T> after = run.only();
    assertSame(before.instance(), after.instance(), "the proxy stays");
    assertEquals(before.ref().instanceId(), after.ref().instanceId(), "the instance id stays");
    assertEquals(before.ref().instanceId(), run.finder.instanceOf(before.instance()).orElseThrow().ref().instanceId(),
      "the host still knows the proxy");
    call(before.instance());
  }

  /** {@code restart} works with a call that is running: it does not wait for the call (EO-D44). */
  @Test
  public void restartWorksWithARunningCall() throws Exception {
    RunningCall<T> running = runningCall();
    assumeTrue(running != null, "the component gives no running call");
    ExecutorService pool = Executors.newCachedThreadPool(r -> {
      Thread thread = new Thread(r, "conformance");
      thread.setDaemon(true);
      return thread;
    });
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      Future<?> call = pool.submit(() -> {
        running.call(entry.instance());
        return null;
      });
      try {
        assertTrue(running.awaitStarted(WAIT_MILLIS), "the call is running");
        Future<?> restart = pool.submit(() -> run.finder.restart(entry));
        try {
          restart.get(WAIT_MILLIS, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e) {
          fail("restart did not return while a call was running: close() must work while a call runs (EO-D44)");
        }
        catch (ExecutionException e) {
          throw new AssertionError("restart failed with a call running", e.getCause());
        }
      }
      finally {
        running.release();
      }
      try {
        call.get(WAIT_MILLIS, TimeUnit.MILLISECONDS);
      }
      catch (ExecutionException e) {
        // a call that had begun stays on the old object; how it ends is the business of the component
      }
      call(entry.instance());
    }
    finally {
      pool.shutdownNow();
    }
  }

  /**
   * A {@code restart} that fails after the old object is closed removes the instance: it is not listed, its proxy is gone,
   * and {@code restart} and {@code reconfigure} of it raise {@code InstanceNotFound} (JH-D69).
   */
  @Test
  public void failedRestartRemovesTheInstance() {
    assumeTrue(usesFactory(), "the host does not use the factory of the check");
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      run.failCreates.set(true);
      TengriException e = assertThrows(TengriException.class, () -> run.finder.restart(entry), "the restart fails");
      assertInstanceOf(ComponentFailedException.class, e.getCause(), "the cause is ComponentFailed");
      run.failCreates.set(false);
      assertTrue(run.finder.find(run.filter).isEmpty(), "the instance is removed");
      assertThrows(IllegalStateException.class, () -> call(entry.instance()), "its proxy is gone");
      TengriException again = assertThrows(TengriException.class, () -> run.finder.restart(entry));
      assertInstanceOf(InstanceNotFoundException.class, again.getCause(), "restart: InstanceNotFound");
      TengriException reconf = assertThrows(TengriException.class, () -> run.finder.reconfigure(entry, validConfig()));
      assertInstanceOf(InstanceNotFoundException.class, reconf.getCause(), "reconfigure: InstanceNotFound");
      run.finder.stop(entry);
    }
  }

  /** A call after {@code stop} fails with the error of an instance that is gone (EO-D34 point 4). */
  @Test
  public void callAfterStopFails() throws Exception {
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      call(entry.instance());
      run.finder.stop(entry);
      assertTrue(run.finder.find(run.filter).isEmpty(), "the instance is stopped");
      assertThrows(IllegalStateException.class, () -> call(entry.instance()), "a call on a stopped instance fails");
    }
  }

  /**
   * A component that has a handle stops only what it started: it cannot stop an instance of the host, and stopping the
   * component leaves the instances that it did not start running (EO-D41, JH-D51). Skipped for a component that does not
   * implement {@link TengriHandleAware}.
   */
  @Test
  public void handleStopsOnlyWhatItStarted() {
    assumeTrue(usesFactory(), "the host does not use the factory of the check");
    try (Run run = new Run()) {
      InstanceEntry<T> entry = run.start();
      TengriHandle handle = run.handle.get();
      assumeTrue(handle != null, "the component takes no handle");
      InstanceEntry<T> hostStarted =
        run.finder.acquire(run.filter, StartPolicy.ALWAYS, validConfig()).orElseThrow();
      ComponentFinder<T> own = handle.finder(contract());
      assertThrows(TengriInvalidCallException.class, () -> own.stop(hostStarted), "the handle cannot stop an instance of the host");
      assertThrows(TengriInvalidCallException.class, () -> own.restart(hostStarted));
      assertThrows(TengriInvalidCallException.class, () -> own.reconfigure(hostStarted, validConfig()));
      InstanceEntry<T> started = own.acquire(run.filter, StartPolicy.ALWAYS, validConfig()).orElseThrow();
      own.stop(started);
      assertFalse(ids(run.finder.find(run.filter)).contains(started.ref().instanceId()), "the handle stops what it started");
      run.finder.stop(entry);
      assertTrue(ids(run.finder.find(run.filter)).contains(hostStarted.ref().instanceId()),
        "stopping the component stopped an instance that it did not start");
      assertThrows(IllegalStateException.class, () -> handle.finder(contract()),
        "the handle of a stopped component fails");
    }
  }

  /**
   * {@code dependency} of the handle gives the proxy of a declared {@code instance} entry, and the proxy of the new value
   * after a {@code reconfigure} (JH-D68, JH-D70). Skipped for a component that gives no {@link #dependency()}.
   */
  @Test
  public void dependencyGivesTheProxyOfADeclaredEntry() {
    Dependency dependency = dependency();
    assumeTrue(dependency != null, "the component declares no dependency");
    assumeTrue(usesFactory(), "the host does not use the factory of the check");
    try (Run run = new Run()) {
      String providerFilter = "(componentId=" + dependency.provider().componentId() + ")";
      InstanceEntry<Object> one = provider(run, dependency, providerFilter);
      InstanceEntry<Object> two = provider(run, dependency, providerFilter);
      InstanceEntry<T> entry =
        run.finder.acquire(run.filter, StartPolicy.ALWAYS, with(validConfig(), dependency.entry(), one)).orElseThrow();
      TengriHandle handle = run.handle.get();
      assumeTrue(handle != null, "the component takes no handle");
      assertSame(one.instance(), handle.dependency(dependency.entry(), dependency.contract()),
        "the proxy of the provider that the config names");
      run.finder.reconfigure(entry, with(validConfig(), dependency.entry(), two));
      assertSame(two.instance(), run.handle.get().dependency(dependency.entry(), dependency.contract()),
        "the proxy of the new value after a reconfigure");
      assertThrows(TengriInvalidCallException.class, () -> handle.dependency("no-such-entry", dependency.contract()),
        "a name that is not an instance entry");
    }
  }

  @SuppressWarnings("unchecked")
  private InstanceEntry<Object> provider(Run run, Dependency dependency, String filter) {
    ComponentFinder<Object> finder = (ComponentFinder<Object>) run.host.finder(dependency.contract());
    InstanceEntry<Object> entry = finder.acquire(filter, StartPolicy.ALWAYS).orElse(null);
    assertNotNull(entry, "the host started the provider");
    return entry;
  }

  private static ComponentConfig with(ComponentConfig config, String entry, InstanceEntry<?> provider) {
    Map<String, String> settings = new HashMap<>(config.settings());
    settings.put(entry, provider.ref().instanceId());
    return new ComponentConfig(settings);
  }

  private static List<String> ids(List<? extends InstanceEntry<?>> entries) {
    return entries.stream().map(e -> e.ref().instanceId()).toList();
  }
}
