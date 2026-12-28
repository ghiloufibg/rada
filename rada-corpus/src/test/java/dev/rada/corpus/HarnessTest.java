package dev.rada.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class HarnessTest {
  static Stream<Fixtures.Fixture> fixtures() {
    return Fixtures.discover().stream();
  }

  @Test
  void corpus_is_not_empty() {
    assertThat(Fixtures.discover()).hasSizeGreaterThanOrEqualTo(6);
  }

  @ParameterizedTest
  @MethodSource("fixtures")
  void original_classes_compile_and_run_under_the_harness(final Fixtures.Fixture fixture) {
    final RoundTrip.Outcome outcome = RoundTrip.verify(fixture, 25, true, new CfrDecompiler());
    // CFR has known defects on a few fixtures; the harness must still reach the recompile stage.
    assertThat(outcome.stage()).isNotEqualTo("compile-original");
  }

  @Test
  void cfr_passes_most_fixtures() {
    final long passed =
        Fixtures.discover().stream()
            .filter(f -> RoundTrip.verify(f, 25, true, new CfrDecompiler()).passed())
            .count();
    assertThat(passed).isGreaterThanOrEqualTo(4);
  }

  @Test
  void harness_reports_recompile_failure() {
    final Fixtures.Fixture fixture = Fixtures.discover().getFirst();
    final RoundTrip.Outcome outcome =
        RoundTrip.verify(fixture, 25, true, classes -> Map.of("Fixture.java", "class Fixture {"));
    assertThat(outcome.passed()).isFalse();
    assertThat(outcome.stage()).isEqualTo("recompile");
  }

  @Test
  void harness_reports_behaviour_difference() {
    final Fixtures.Fixture fixture = Fixtures.discover().getFirst();
    final String wrong =
        "public class Fixture { public static String run() { return \"different\"; } }";
    final RoundTrip.Outcome outcome =
        RoundTrip.verify(fixture, 25, true, classes -> Map.of("Fixture.java", wrong));
    assertThat(outcome.passed()).isFalse();
    assertThat(outcome.stage()).isEqualTo("behaviour");
  }

  @Test
  void fixtures_compile_for_every_target_release() {
    for (final Fixtures.Fixture fixture : Fixtures.discover()) {
      for (final int release : Fixtures.TARGET_RELEASES) {
        if (!fixture.supports(release)) {
          continue;
        }
        final var dir = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"));
        final JavaCompilation.Result result =
            JavaCompilation.compile(
                fixture.directory(),
                dir.resolve("rada-" + fixture.name() + "-" + release),
                release,
                true);
        assertThat(result.success())
            .as(fixture + "@" + release + ": " + result.diagnostics())
            .isTrue();
      }
    }
  }
}
