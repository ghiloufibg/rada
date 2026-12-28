package dev.rada.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Pins the exact decompiled text of selected fixtures so readability regressions are visible in
 * review. Refresh the stored files with {@code -Drada.golden.update=true} and inspect the diff.
 */
class GoldenOutputTest {
  private static final List<String> FIXTURES =
      List.of(
          "p1-fields",
          "p2-branches",
          "p2-loops",
          "p2-switch",
          "p2-variables",
          "p3-exceptions",
          "p4-strings",
          "p4-statements",
          "p4-lambdas",
          "p4-enums",
          "p4-records",
          "p4-inner",
          "p5-generics",
          "p5-switch",
          "p5-modern",
          "p5-patterns",
          "p5-annotations",
          "p5-enumswitch");

  static Stream<String> fixtures() {
    return FIXTURES.stream();
  }

  private static Path goldenFile(final String fixture) {
    return Path.of("src/test/resources/golden").resolve(fixture + ".java.txt");
  }

  @ParameterizedTest
  @MethodSource("fixtures")
  void decompiled_output_matches_the_stored_golden_file(final String name, @TempDir final Path work)
      throws IOException {
    final Fixtures.Fixture fixture =
        Fixtures.discover().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    final Path classes = work.resolve("classes");
    final JavaCompilation.Result compiled =
        JavaCompilation.compile(fixture.directory(), classes, 21, true);
    assertThat(compiled.success()).as(compiled.diagnostics()).isTrue();

    final Map<String, String> sources = new RadaDecompiler().decompile(classes);
    final String actual = normalize(sources.get("Fixture.java"));

    final Path golden = goldenFile(name);
    if (Boolean.getBoolean("rada.golden.update")) {
      Files.createDirectories(golden.getParent());
      Files.writeString(golden, actual);
    }
    assertThat(Files.exists(golden)).as("missing golden file " + golden).isTrue();
    assertThat(actual).isEqualTo(normalize(Files.readString(golden)));
  }

  private static String normalize(final String text) {
    return text.replace("\r\n", "\n");
  }
}
