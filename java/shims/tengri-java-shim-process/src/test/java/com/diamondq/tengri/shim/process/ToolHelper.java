package com.diamondq.tengri.shim.process;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * The small program that the tests of the calls of a method run with the JDK {@code java} launcher (JX-D3 point 4). The
 * first argument is the mode; the rest are its arguments.
 */
public final class ToolHelper {

  private ToolHelper() {
  }

  private static void out(byte[] bytes)
    throws IOException {
    System.out.write(bytes);
    System.out.flush();
  }

  private static void out(String text)
    throws IOException {
    out(text.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * @param args the mode and its arguments
   * @throws Exception when the mode fails
   */
  public static void main(String[] args)
    throws Exception {
    String mode = args[0];
    switch (mode) {
      case "args" -> {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
          if (i > 1) sb.append('\u001f');
          sb.append(args[i]);
        }
        out(sb.toString());
      }
      case "env" -> {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(System.getenv()).entrySet())
          sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        out(sb.toString());
      }
      case "cwd" -> out(Path.of("").toAbsolutePath().toRealPath().toString());
      case "cat" -> out(System.in.readAllBytes());
      case "json" -> out("{\"name\":\"x\",\"count\":3,\"a\":{\"b\":5},\"extra\":true}");
      case "write" -> Files.writeString(Path.of(args[1]), args[2], StandardCharsets.UTF_8);
      case "writeBytes" -> {
        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++)
          all[i] = (byte) i;
        Files.write(Path.of(args[1]), all);
      }
      case "link" -> Files.createSymbolicLink(Path.of(args[1]), Path.of(args[2]));
      case "stderr" -> {
        System.err.print(args[1]);
        System.err.flush();
      }
      case "fail" -> {
        System.err.print(args[2]);
        System.err.flush();
        System.exit(Integer.parseInt(args[1]));
      }
      case "stderrSleep" -> {
        System.err.print(args[1]);
        System.err.flush();
        Thread.sleep(120_000);
      }
      case "sleep" -> Thread.sleep(120_000);
      case "spawn" -> {
        String java = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase()
          .startsWith("windows") ? "java.exe" : "java").toString();
        Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ToolHelper.class
          .getName(), "sleep").start();
        Files.writeString(Path.of(args[1]), Long.toString(child.pid()), StandardCharsets.UTF_8);
        Thread.sleep(120_000);
      }
      case "flood" -> {
        byte[] chunk = new byte[1000];
        java.util.Arrays.fill(chunk, (byte) 'x');
        for (int i = 0; i < Integer.parseInt(args[1]); i++)
          System.out.write(chunk);
        System.out.flush();
      }
      case "bigecho" -> {
        byte[] chunk = new byte[1000];
        java.util.Arrays.fill(chunk, (byte) 'x');
        for (int i = 0; i < 1000; i++)
          System.out.write(chunk);
        System.out.flush();
        try (InputStream in = System.in) {
          out("|" + in.readAllBytes().length);
        }
      }
      case "exit" -> {
        out("out");
        System.err.print("err");
        System.err.flush();
        System.exit(Integer.parseInt(args[1]));
      }
      default -> throw new IllegalArgumentException("unknown mode " + mode);
    }
  }
}
