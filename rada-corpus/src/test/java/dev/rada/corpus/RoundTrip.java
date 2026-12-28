package dev.rada.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

final class RoundTrip {
  private RoundTrip() {}

  interface TestDecompiler {
    Map<String, String> decompile(Path classesDir);
  }

  record Outcome(boolean passed, String stage, String detail) {
    static Outcome pass() {
      return new Outcome(true, "ok", "");
    }

    static Outcome fail(final String stage, final String detail) {
      return new Outcome(false, stage, detail);
    }

    @Override
    public String toString() {
      return stage + ": " + detail;
    }
  }

  static Outcome verify(
      final Fixtures.Fixture fixture,
      final int release,
      final boolean debugInfo,
      final TestDecompiler decompiler) {
    final Path work = createTempDirectory();
    try {
      final Path original = work.resolve("original");
      final JavaCompilation.Result compiled =
          JavaCompilation.compile(fixture.directory(), original, release, debugInfo);
      if (!compiled.success()) {
        return Outcome.fail("compile-original", compiled.diagnostics());
      }
      final String expected = ClassRunner.run(original);

      final Map<String, String> sources = new TreeMap<>(decompiler.decompile(original));
      final Path sourceDir = work.resolve("decompiled");
      for (final Map.Entry<String, String> source : sources.entrySet()) {
        final Path target = sourceDir.resolve(source.getKey());
        Files.createDirectories(target.getParent());
        Files.writeString(target, source.getValue());
      }

      final Path recompiledDir = work.resolve("recompiled");
      final JavaCompilation.Result recompiled =
          JavaCompilation.compile(sourceDir, recompiledDir, release, debugInfo);
      if (!recompiled.success()) {
        return Outcome.fail("recompile", recompiled.diagnostics() + "\n" + dump(sources));
      }
      final String actual = ClassRunner.run(recompiledDir);
      if (!expected.equals(actual)) {
        return Outcome.fail(
            "behaviour", "expected <" + expected + "> but was <" + actual + ">\n" + dump(sources));
      }
      return Outcome.pass();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      deleteQuietly(work);
    }
  }

  private static String dump(final Map<String, String> sources) {
    final StringBuilder out = new StringBuilder();
    sources.forEach((name, text) -> out.append("---- ").append(name).append("\n").append(text));
    return out.toString();
  }

  private static Path createTempDirectory() {
    try {
      return Files.createTempDirectory("rada-roundtrip");
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void deleteQuietly(final Path directory) {
    try (final var walk = Files.walk(directory)) {
      walk.sorted(java.util.Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (final IOException ignored) {
                  // best-effort cleanup of a temp directory
                }
              });
    } catch (final IOException ignored) {
      // best-effort cleanup of a temp directory
    }
  }
}
