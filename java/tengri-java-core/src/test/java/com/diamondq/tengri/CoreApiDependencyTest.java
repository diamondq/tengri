package com.diamondq.tengri;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * JH-D2: the core API does not depend on a shim.
 */
class CoreApiDependencyTest {

  private static final String SHIM_PREFIX = "tengri-java-shim";

  @Test
  void jh_d2_pom_declares_no_shim_dependency() throws Exception {
    Path pom = Path.of("pom.xml");
    assertTrue(Files.exists(pom), "the test runs in the module folder");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    Document document = factory.newDocumentBuilder().parse(pom.toFile());
    NodeList dependencies = document.getElementsByTagName("dependency");
    List<String> shims = new ArrayList<>();
    for (int i = 0; i < dependencies.getLength(); i++) {
      org.w3c.dom.Element dependency = (org.w3c.dom.Element) dependencies.item(i);
      NodeList artifacts = dependency.getElementsByTagName("artifactId");
      if (artifacts.getLength() > 0) {
        String artifactId = artifacts.item(0).getTextContent().trim();
        if (artifactId.startsWith(SHIM_PREFIX)) {
          shims.add(artifactId);
        }
      }
    }
    assertTrue(shims.isEmpty(), "tengri-core must not depend on a shim, but depends on " + shims);
  }

  @Test
  void jh_d2_classpath_holds_no_shim() {
    List<String> shims = new ArrayList<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      String name = Path.of(entry).getFileName() == null ? "" : Path.of(entry).getFileName().toString();
      if (name.startsWith(SHIM_PREFIX)) {
        shims.add(entry);
      }
    }
    assertTrue(shims.isEmpty(), "the class path of tengri-core must hold no shim, but holds " + shims);
  }

  @Test
  void jh_d2_no_class_of_a_shim_is_visible() {
    assertFalse(classIsVisible("com.diamondq.tengri.shim.jar.Anything"));
    assertFalse(classIsVisible("com.diamondq.tengri.shim.embedded.Anything"));
  }

  private static boolean classIsVisible(String name) {
    try {
      Class.forName(name, false, CoreApiDependencyTest.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }
}
