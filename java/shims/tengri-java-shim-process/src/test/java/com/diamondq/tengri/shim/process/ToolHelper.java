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
   * A small HTTP server: {@code serve <port> [option=value ...]}. It answers 200 {@code ok} to any path. The options are
   * {@code delay=<millis>} before it listens, {@code spawn=<file>} (a child that sleeps, its pid written to the file),
   * {@code until=<file>} (it ends with 0 when the file exists), {@code dieAfter=<millis>:<code>} (it writes {@code died}
   * to stderr and exits with the code) and {@code print=<text>} (a line of stdout once it listens).
   */
  private static void serve(String[] args)
    throws Exception {
    int port = Integer.parseInt(args[1]);
    long delay = 0;
    String spawn = null;
    String until = null;
    long dieAfter = -1;
    int dieCode = 0;
    String print = null;
    for (int i = 2; i < args.length; i++) {
      String[] kv = args[i].split("=", 2);
      switch (kv[0]) {
        case "delay" -> delay = Long.parseLong(kv[1]);
        case "spawn" -> spawn = kv[1];
        case "until" -> until = kv[1];
        case "dieAfter" -> {
          String[] parts = kv[1].split(":");
          dieAfter = Long.parseLong(parts[0]);
          dieCode = Integer.parseInt(parts[1]);
        }
        case "print" -> print = kv[1];
        default -> throw new IllegalArgumentException("unknown option " + kv[0]);
      }
    }
    Thread.sleep(delay);
    if (spawn != null) {
      String java = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase()
        .startsWith("windows") ? "java.exe" : "java").toString();
      Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ToolHelper.class
        .getName(), "sleep").start();
      Files.writeString(Path.of(spawn), Long.toString(child.pid()), StandardCharsets.UTF_8);
    }
    com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress(
      java.net.InetAddress.getLoopbackAddress(), port), 0);
    server.createContext("/", exchange -> {
      byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    out((print == null ? "listening" : print) + "\n");
    long started = System.currentTimeMillis();
    while (true) {
      Thread.sleep(50);
      if (until != null && Files.exists(Path.of(until))) System.exit(0);
      if (dieAfter >= 0 && System.currentTimeMillis() - started >= dieAfter) {
        System.err.println("died");
        System.err.flush();
        System.exit(dieCode);
      }
    }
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
      case "serve" -> serve(args);
      case "listen" -> {
        java.net.ServerSocket socket = new java.net.ServerSocket(Integer.parseInt(args[1]), 5, java.net.InetAddress
          .getLoopbackAddress());
        out("listening\n");
        socket.accept();
        Thread.sleep(120_000);
      }
      case "probe" -> {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) java.net.URI.create(args[1]).toURL().openConnection();
        System.exit(c.getResponseCode() == 200 ? 0 : 1);
      }
      case "stderrLine" -> {
        System.err.println(args[1]);
        System.err.flush();
        Thread.sleep(120_000);
      }
      case "stdoutSleep" -> {
        out(args[1] + "\n");
        Thread.sleep(120_000);
      }
      case "lines" -> {
        for (int i = 1; i <= Integer.parseInt(args[1]); i++)
          out("line " + i + "\n");
        System.exit(Integer.parseInt(args[2]));
      }
      case "capture" -> {
        // capture <seenFile> <replyFile>: appends stdin and a newline to the seen file, prints the reply file or null
        Path seen = Path.of(args[1]);
        Files.writeString(seen, new String(System.in.readAllBytes(), StandardCharsets.UTF_8) + "\n",
          StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        Path reply = Path.of(args[2]);
        out(Files.exists(reply) ? Files.readString(reply, StandardCharsets.UTF_8) : "null");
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
