package com.diamondq.tengri.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests of {@link ComponentJars}. */
class ComponentJarsTest {

  @TempDir
  Path root;

  @Test
  void jarFolderHoldsOnlyJars() throws Exception {
    Path jarFolder = Files.createDirectory(root.resolve("jars"));
    ComponentJars.build(jarFolder.resolve("a.jar"), Map.of("test.A", "package test; public class A {}"),
      Map.of("Test-Header", "x"));
    try (var list = Files.list(jarFolder)) {
      List<Path> entries = list.collect(Collectors.toList());
      assertEquals(1, entries.size());
      assertTrue(entries.get(0).getFileName().toString().endsWith(".jar"));
    }
  }
}
