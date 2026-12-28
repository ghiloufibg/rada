package dev.rada.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Features the decompiler does not recover must degrade to a visible placeholder, not crash. */
class UnsupportedFeatureTest {
  private static final String PATTERN_SWITCH =
      """
      public class Fixture {
        sealed interface Shape permits Circle, Square {}
        record Circle(int r) implements Shape {}
        record Square(int s) implements Shape {}

        static int area(Shape shape) {
          return switch (shape) {
            case Circle(int radius) -> 3 * radius * radius;
            case Square(int side) -> side * side;
          };
        }

        static int other(int x) {
          return x + 1;
        }

        public static String run() {
          return String.valueOf(other(1));
        }
      }
      """;

  @Test
  void a_record_deconstruction_pattern_degrades_without_breaking_the_class(@TempDir final Path dir)
      throws IOException {
    final Path sources = dir.resolve("src");
    Files.createDirectories(sources);
    Files.writeString(sources.resolve("Fixture.java"), PATTERN_SWITCH);
    final Path classes = dir.resolve("classes");
    final JavaCompilation.Result compiled = JavaCompilation.compile(sources, classes, 21, true);
    assertThat(compiled.success()).as(compiled.diagnostics()).isTrue();

    final Map<String, String> decompiled = new RadaDecompiler().decompile(classes);
    final String source = decompiled.get("Fixture.java");

    assertThat(source)
        .contains("static int area(")
        .contains("// Rada: could not print this method")
        .contains("Pattern switch was not recovered")
        .contains("static int other(int x)")
        .contains("return x + 1;");

    final Path out = dir.resolve("out");
    Files.createDirectories(out);
    Files.writeString(out.resolve("Fixture.java"), source);
    final JavaCompilation.Result recompiled =
        JavaCompilation.compile(out, dir.resolve("recompiled"), 21, true);
    assertThat(recompiled.success()).as(recompiled.diagnostics()).isTrue();
    assertThat(ClassRunner.run(dir.resolve("recompiled"))).isEqualTo("2");
  }
}
