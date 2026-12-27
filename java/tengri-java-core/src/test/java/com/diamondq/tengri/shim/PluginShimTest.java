package com.diamondq.tengri.shim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * EO-D10 and EO-D12: the Java plugin shim interface, run by a fake shim and a fake plugin.
 */
class PluginShimTest {

  /** A fake shim that runs fake plugins in memory. */
  static final class FakeShim implements PluginShim {
    final Map<String, Boolean> running = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    final Set<String> locked;
    PluginShim other;

    FakeShim(Set<String> locked) {
      this.locked = locked;
    }

    private void check(PluginRef plugin) throws PluginNotFoundException {
      if (!running.containsKey(plugin.pluginId()))
        throw new PluginNotFoundException(plugin.pluginId());
      if (locked.contains(plugin.pluginId()))
        throw new AuthenticationFailedException(plugin.pluginId());
    }

    @Override
    public void start(PluginRef plugin) throws PluginNotFoundException, PluginFailedException {
      running.putIfAbsent(plugin.pluginId(), Boolean.FALSE);
      check(plugin);
      calls.add("start");
      running.put(plugin.pluginId(), Boolean.TRUE);
    }

    @Override
    public void stop(PluginRef plugin) throws PluginNotFoundException, PluginFailedException {
      check(plugin);
      calls.add("stop");
      running.put(plugin.pluginId(), Boolean.FALSE);
    }

    @Override
    public boolean isReady(PluginRef plugin) throws PluginNotFoundException {
      check(plugin);
      return running.get(plugin.pluginId());
    }

    @Override
    public void restart(PluginRef plugin) throws PluginNotFoundException, PluginFailedException {
      stop(plugin);
      start(plugin);
      calls.add("restart");
    }

    @Override
    public void handOver(PluginRef plugin, String shimId) throws PluginNotFoundException, PluginFailedException {
      check(plugin);
      if (other == null)
        throw new PluginFailedException(plugin.pluginId(), "no shim " + shimId);
      running.remove(plugin.pluginId());
      other.start(plugin);
    }
  }

  private static PluginRef ref(String id) {
    return new PluginRef(id, Map.of());
  }

  @Test
  void eo_d10_startCheckRestartStop() throws Exception {
    FakeShim shim = new FakeShim(Set.of());
    PluginRef plugin = ref("p1");
    shim.start(plugin);
    assertTrue(shim.isReady(plugin));
    shim.restart(plugin);
    assertTrue(shim.isReady(plugin));
    shim.stop(plugin);
    assertFalse(shim.isReady(plugin));
    assertEquals(List.of("start", "stop", "start", "restart", "stop"), shim.calls);
  }

  @Test
  void eo_d10_unknownPluginIsNotFound() {
    FakeShim shim = new FakeShim(Set.of());
    assertThrows(PluginNotFoundException.class, () -> shim.isReady(ref("none")));
  }

  @Test
  void eo_d10_handOverToAnotherShim() throws Exception {
    FakeShim first = new FakeShim(Set.of());
    FakeShim second = new FakeShim(Set.of());
    first.other = second;
    PluginRef plugin = ref("p1");
    first.start(plugin);
    first.handOver(plugin, "second");
    assertTrue(second.isReady(plugin));
    assertThrows(PluginNotFoundException.class, () -> first.isReady(plugin));
  }

  @Test
  void eo_d10_noLeasingAndFiveOperations() {
    Set<String> names = new java.util.TreeSet<>();
    for (java.lang.reflect.Method method : PluginShim.class.getDeclaredMethods())
      names.add(method.getName());
    assertEquals(Set.of("start", "stop", "isReady", "restart", "handOver"), names);
  }

  @Test
  void eo_d12_authenticationFailureIsRaisedAsAnError() throws Exception {
    FakeShim shim = new FakeShim(Set.of("locked"));
    PluginRef plugin = ref("locked");
    shim.running.put("locked", Boolean.FALSE);
    AuthenticationFailedException error = assertThrows(AuthenticationFailedException.class, () -> shim.start(plugin));
    assertEquals("locked", error.pluginId());
    assertInstanceOf(RuntimeException.class, error);
    assertThrows(AuthenticationFailedException.class, () -> shim.isReady(plugin));
  }
}
