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
 * JH-D37 point 1: the API does not depend on a shim or on the implementation.
 */
class ApiDependencyTest {

  private static final String SHIM_PREFIX = "tengri-java-shim";

  private static final String IMPL_PREFIX = "tengri-java-impl";

  @Test
  void jh_d37_pom_declares_no_shim_dependency() throws Exception {
    List<String> shims = declared(SHIM_PREFIX);
    assertTrue(shims.isEmpty(), "tengri-java-api must not depend on a shim, but depends on " + shims);
  }

  @Test
  void jh_d37_pom_declares_no_impl_dependency() throws Exception {
    List<String> impls = declared(IMPL_PREFIX);
    assertTrue(impls.isEmpty(), "tengri-java-api must not depend on the implementation, but depends on " + impls);
  }

  @Test
  void jh_d37_classpath_holds_no_shim() {
    List<String> shims = onClassPath(SHIM_PREFIX);
    assertTrue(shims.isEmpty(), "the class path of tengri-java-api must hold no shim, but holds " + shims);
  }

  @Test
  void jh_d37_classpath_holds_no_impl() {
    List<String> impls = onClassPath(IMPL_PREFIX);
    assertTrue(impls.isEmpty(), "the class path of tengri-java-api must hold no implementation, but holds " + impls);
  }

  @Test
  void jh_d37_no_class_of_a_shim_is_visible() {
    assertFalse(classIsVisible("com.diamondq.tengri.shim.jar.Anything"));
    assertFalse(classIsVisible("com.diamondq.tengri.shim.embedded.Anything"));
  }

  /** JH-D37 point 5, JH-D38: only the test scope of a shim may name the implementation. */
  @Test
  void jh_d37_shims_schema_generator_and_test_support_depend_on_the_api_only() throws Exception {
    List<Path> poms = new ArrayList<>();
    try (java.util.stream.Stream<Path> shims = Files.list(Path.of("..", "shims"))) {
      shims.forEach(shim -> poms.add(shim.resolve("pom.xml")));
    }
    poms.add(Path.of("..", "tengri-java-schema-generator", "pom.xml"));
    poms.add(Path.of("..", "tengri-java-test-support", "pom.xml"));
    assertTrue(poms.size() >= 6, "the shims and the two modules are found: " + poms);
    List<String> broken = new ArrayList<>();
    for (Path pom : poms) {
      boolean shim = pom.toString().contains("shims");
      Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
      NodeList dependencies = document.getElementsByTagName("dependency");
      for (int i = 0; i < dependencies.getLength(); i++) {
        org.w3c.dom.Element dependency = (org.w3c.dom.Element) dependencies.item(i);
        String artifact = text(dependency, "artifactId");
        if (artifact != null && artifact.startsWith(IMPL_PREFIX) && !(shim && "test".equals(text(dependency, "scope")))) {
          broken.add(pom + " depends on " + artifact);
        }
      }
    }
    assertTrue(broken.isEmpty(), "these modules depend on the implementation: " + broken);
  }

  private static String text(org.w3c.dom.Element parent, String tag) {
    NodeList nodes = parent.getElementsByTagName(tag);
    return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent().trim();
  }

  private static List<String> declared(String prefix) throws Exception {
    Path pom = Path.of("pom.xml");
    assertTrue(Files.exists(pom), "the test runs in the module folder");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    Document document = factory.newDocumentBuilder().parse(pom.toFile());
    NodeList dependencies = document.getElementsByTagName("dependency");
    List<String> found = new ArrayList<>();
    for (int i = 0; i < dependencies.getLength(); i++) {
      org.w3c.dom.Element dependency = (org.w3c.dom.Element) dependencies.item(i);
      NodeList artifacts = dependency.getElementsByTagName("artifactId");
      if (artifacts.getLength() > 0) {
        String artifactId = artifacts.item(0).getTextContent().trim();
        if (artifactId.startsWith(prefix)) {
          found.add(artifactId);
        }
      }
    }
    return found;
  }

  private static List<String> onClassPath(String prefix) {
    List<String> found = new ArrayList<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      String name = Path.of(entry).getFileName() == null ? "" : Path.of(entry).getFileName().toString();
      if (name.startsWith(prefix)) {
        found.add(entry);
      }
    }
    return found;
  }

  private static boolean classIsVisible(String name) {
    try {
      Class.forName(name, false, ApiDependencyTest.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }
}
