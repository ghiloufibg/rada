package dev.rada.corpus;

import dev.rada.cli.Decompiler;
import dev.rada.core.DecompilerOptions;
import dev.rada.reader.ClassBytes;
import dev.rada.reader.ClassInputs;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Decompiles a real library, recompiles the output and reports how much of it compiles. It needs
 * the network and several minutes, so it only runs with {@code -Drada.realworld=true}; the report
 * is written to {@code target/realworld/report.md}.
 */
@EnabledIfSystemProperty(named = "rada.realworld", matches = "true")
class RealWorldValidationTest {
  private record Subject(String name, String url, int release, List<String> dependencies) {
    List<Path> classpath() {
      return dependencies.stream().map(RealWorld::download).toList();
    }
  }

  private static final List<Subject> SUBJECTS =
      List.of(
          new Subject(
              "commons-lang3-3.17.0",
              "https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar",
              8,
              List.of()),
          new Subject(
              "guava-23.3-jre",
              "https://repo1.maven.org/maven2/com/google/guava/guava/23.3-jre/guava-23.3-jre.jar",
              8,
              List.of(
                  "https://repo1.maven.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar",
                  "https://repo1.maven.org/maven2/org/checkerframework/checker-compat-qual/2.0.0/checker-compat-qual-2.0.0.jar",
                  "https://repo1.maven.org/maven2/com/google/errorprone/error_prone_annotations/2.0.18/error_prone_annotations-2.0.18.jar",
                  "https://repo1.maven.org/maven2/com/google/j2objc/j2objc-annotations/1.1/j2objc-annotations-1.1.jar",
                  "https://repo1.maven.org/maven2/org/codehaus/mojo/animal-sniffer-annotations/1.14/animal-sniffer-annotations-1.14.jar")));

  private static final Path WORK = Path.of("target/realworld");

  @Test
  void report() throws IOException {
    final StringBuilder report = new StringBuilder("# Real-world validation\n\n");
    for (final Subject subject : SUBJECTS) {
      report.append(validate(subject));
    }
    Files.createDirectories(WORK);
    Files.writeString(WORK.resolve("report.md"), report);
    System.out.println(report);
  }

  private String validate(final Subject subject) throws IOException {
    final Path jar = RealWorld.download(subject.url());
    final Path classes = WORK.resolve(subject.name() + "/classes");
    RealWorld.deleteTree(classes);
    RealWorld.extract(jar, classes);

    final StringBuilder out = new StringBuilder("## " + subject.name() + "\n\n");
    final List<ClassBytes> input = ClassInputs.read(classes);
    out.append("Classes in the jar: ").append(input.size()).append("\n\n");

    out.append(rada(subject, input));
    out.append(cfr(subject, classes));
    out.append(vineflower(subject, classes));
    return out.toString();
  }

  private String rada(final Subject subject, final List<ClassBytes> input) {
    final long start = System.nanoTime();
    final Map<String, String> sources =
        new Decompiler(DecompilerOptions.defaults().withoutHeader()).decompile(input);
    final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    final long failedMethods =
        sources.values().stream()
            .mapToLong(s -> s.lines().filter(l -> l.contains("// Rada: could not")).count())
            .sum();
    final Path directory = WORK.resolve(subject.name() + "/rada-src");
    RealWorld.deleteTree(directory);
    RealWorld.write(sources, directory);
    final RealWorld.Compilation compilation =
        RealWorld.compile(
            directory,
            WORK.resolve(subject.name() + "/rada-out"),
            subject.release(),
            subject.classpath());
    return section("Ráða", sources.size(), millis, failedMethods, compilation);
  }

  private String cfr(final Subject subject, final Path classes) {
    final long start = System.nanoTime();
    final Map<String, String> sources = new CfrDecompiler().decompile(classes);
    final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    final Path directory = WORK.resolve(subject.name() + "/cfr-src");
    RealWorld.deleteTree(directory);
    RealWorld.write(sources, directory);
    final RealWorld.Compilation compilation =
        RealWorld.compile(
            directory,
            WORK.resolve(subject.name() + "/cfr-out"),
            subject.release(),
            subject.classpath());
    return section("CFR", sources.size(), millis, -1, compilation);
  }

  private String vineflower(final Subject subject, final Path classes) throws IOException {
    final Path directory = WORK.resolve(subject.name() + "/vineflower-src");
    RealWorld.deleteTree(directory);
    Files.createDirectories(directory);
    final Path jar = locate("org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler");
    final long start = System.nanoTime();
    try {
      final Process process =
          new ProcessBuilder(
                  Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                  "-cp",
                  jar.toString(),
                  "org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler",
                  classes.toString(),
                  directory.toString())
              .redirectErrorStream(true)
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .start();
      if (!process.waitFor(10, TimeUnit.MINUTES)) {
        process.destroyForcibly();
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    final RealWorld.Compilation compilation =
        RealWorld.compile(
            directory,
            WORK.resolve(subject.name() + "/vineflower-out"),
            subject.release(),
            subject.classpath());
    return section("Vineflower", compilation.files(), millis, -1, compilation);
  }

  private static Path locate(final String className) {
    try {
      return Path.of(
          Class.forName(className).getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (final ReflectiveOperationException | java.net.URISyntaxException e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }

  private static String section(
      final String decompiler,
      final int files,
      final long millis,
      final long failedMethods,
      final RealWorld.Compilation compilation) {
    final StringBuilder sb = new StringBuilder("### ").append(decompiler).append("\n\n");
    sb.append("- source files produced: ").append(files).append('\n');
    sb.append("- decompilation time: ").append(millis).append(" ms\n");
    if (failedMethods >= 0) {
      sb.append("- methods replaced by a failure placeholder: ").append(failedMethods).append('\n');
    }
    sb.append("- files that recompile without errors: ")
        .append(compilation.cleanFiles())
        .append(" of ")
        .append(compilation.files())
        .append(
            String.format(
                " (%.1f%%)%n",
                100.0 * compilation.cleanFiles() / Math.max(1, compilation.files())));
    sb.append("- compile errors: ").append(compilation.errors()).append("\n\n");
    sb.append("Most common errors:\n\n```\n")
        .append(compilation.topMessages(12))
        .append("\n```\n\n");
    return sb.toString();
  }
}
