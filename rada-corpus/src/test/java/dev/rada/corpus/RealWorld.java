package dev.rada.corpus;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/** Helpers for the real-world validation: fetching jars and measuring how far output recompiles. */
final class RealWorld {
  private static final Path CACHE = Path.of("target/realworld/cache");

  private RealWorld() {}

  static Path download(final String url) {
    try {
      Files.createDirectories(CACHE);
      final Path target = CACHE.resolve(url.substring(url.lastIndexOf('/') + 1));
      if (Files.exists(target) && Files.size(target) > 0) {
        return target;
      }
      final HttpResponse<InputStream> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create(url)).build(),
                  HttpResponse.BodyHandlers.ofInputStream());
      if (response.statusCode() != 200) {
        throw new IOException("HTTP " + response.statusCode() + " for " + url);
      }
      try (final InputStream in = response.body()) {
        Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      }
      return target;
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  static void extract(final Path jar, final Path directory) {
    try (final ZipFile zip = new ZipFile(jar.toFile())) {
      final var entries = zip.entries();
      while (entries.hasMoreElements()) {
        final ZipEntry entry = entries.nextElement();
        if (entry.isDirectory() || entry.getName().startsWith("META-INF/")) {
          continue;
        }
        final Path target = directory.resolve(entry.getName());
        Files.createDirectories(target.getParent());
        try (final InputStream in = zip.getInputStream(entry)) {
          Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static void deleteTree(final Path directory) {
    if (!Files.exists(directory)) {
      return;
    }
    try (final Stream<Path> walk = Files.walk(directory)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.delete(p);
                } catch (final IOException e) {
                  throw new UncheckedIOException(e);
                }
              });
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static void write(final Map<String, String> sources, final Path directory) {
    try {
      for (final Map.Entry<String, String> e : sources.entrySet()) {
        final Path target = directory.resolve(e.getKey());
        Files.createDirectories(target.getParent());
        Files.writeString(target, e.getValue());
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Result of compiling a source tree: files and errors counted, with the commonest messages. */
  record Compilation(int files, int filesWithErrors, int errors, Map<String, Integer> messages) {
    int cleanFiles() {
      return files - filesWithErrors;
    }

    String topMessages(final int limit) {
      return messages.entrySet().stream()
          .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
          .limit(limit)
          .map(e -> String.format("%6d  %s", e.getValue(), e.getKey()))
          .collect(Collectors.joining("\n"));
    }
  }

  static Compilation compile(
      final Path sourceRoot, final Path output, final int release, final List<Path> classpath) {
    final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (final StandardJavaFileManager files =
            compiler.getStandardFileManager(diagnostics, null, null);
        final Stream<Path> walk = Files.walk(sourceRoot)) {
      Files.createDirectories(output);
      final List<Path> sources = walk.filter(p -> p.toString().endsWith(".java")).toList();
      final String cp =
          classpath.stream()
              .map(Path::toString)
              .collect(Collectors.joining(java.io.File.pathSeparator));
      final java.util.ArrayList<String> options =
          new java.util.ArrayList<>(
              List.of(
                  "--release",
                  Integer.toString(release),
                  "-proc:none",
                  "-Xlint:none",
                  "-nowarn",
                  "-Xmaxerrs",
                  "100000",
                  "-encoding",
                  "UTF-8",
                  "-d",
                  output.toString()));
      if (!cp.isEmpty()) {
        options.addAll(List.of("-cp", cp));
      }
      // javac attributes nothing once any file fails to parse, so files with syntax errors are
      // found first and left out; the others are then compiled for their semantic errors.
      final Map<String, Integer> messages = new TreeMap<>();
      final java.util.Set<String> bad = new java.util.HashSet<>();
      int errors = 0;
      final DiagnosticCollector<JavaFileObject> parseDiagnostics = new DiagnosticCollector<>();
      final com.sun.source.util.JavacTask parser =
          (com.sun.source.util.JavacTask)
              compiler.getTask(
                  null,
                  files,
                  parseDiagnostics,
                  options,
                  null,
                  files.getJavaFileObjectsFromPaths(sources));
      parser.parse();
      for (final Diagnostic<? extends JavaFileObject> d : parseDiagnostics.getDiagnostics()) {
        if (d.getKind() == Diagnostic.Kind.ERROR && d.getSource() != null) {
          errors++;
          bad.add(d.getSource().getName());
          messages.merge(
              "[syntax] "
                  + normalise(
                      d.getMessage(java.util.Locale.ENGLISH).lines().findFirst().orElse("")),
              1,
              Integer::sum);
        }
      }
      final List<Path> parsable =
          sources.stream().filter(p -> !bad.contains(p.toString())).toList();
      compiler
          .getTask(
              null, files, diagnostics, options, null, files.getJavaFileObjectsFromPaths(parsable))
          .call();
      for (final Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
        if (d.getKind() != Diagnostic.Kind.ERROR) {
          continue;
        }
        errors++;
        if (d.getSource() != null) {
          bad.add(d.getSource().getName());
        }
        messages.merge(
            normalise(d.getMessage(java.util.Locale.ENGLISH).lines().findFirst().orElse("")),
            1,
            Integer::sum);
      }
      return new Compilation(sources.size(), bad.size(), errors, messages);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Drops the names so that the same kind of error groups together. */
  private static String normalise(final String message) {
    final String key =
        message.replaceAll("\\b[a-z][A-Za-z0-9_$]*(\\.[A-Za-z0-9_$]+)+\\b", "<name>");
    return key.length() > 110 ? key.substring(0, 110) : key;
  }
}
