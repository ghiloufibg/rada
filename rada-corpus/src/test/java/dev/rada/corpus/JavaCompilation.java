package dev.rada.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

final class JavaCompilation {
  private JavaCompilation() {}

  record Result(boolean success, String diagnostics) {}

  static Result compile(
      final Path sourceRoot, final Path outputDir, final int release, final boolean debugInfo) {
    final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (final StandardJavaFileManager files =
            compiler.getStandardFileManager(diagnostics, null, null);
        final Stream<Path> walk = Files.walk(sourceRoot)) {
      Files.createDirectories(outputDir);
      final List<Path> sources = walk.filter(p -> p.toString().endsWith(".java")).toList();
      final List<String> options = new ArrayList<>();
      options.addAll(List.of("--release", Integer.toString(release)));
      options.add(debugInfo ? "-g" : "-g:none");
      options.addAll(List.of("-proc:none", "-Xlint:none", "-nowarn", "-d", outputDir.toString()));
      final boolean ok =
          compiler
              .getTask(
                  null,
                  files,
                  diagnostics,
                  options,
                  null,
                  files.getJavaFileObjectsFromPaths(sources))
              .call();
      final String text =
          diagnostics.getDiagnostics().stream()
              .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
              .map(Object::toString)
              .collect(Collectors.joining("\n"));
      return new Result(ok, text);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
