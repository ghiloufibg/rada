package dev.rada.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class RadaRoundTripTest {
  record Case(Fixtures.Fixture fixture, int release, boolean debugInfo) {
    @Override
    public String toString() {
      return fixture + " @" + release + (debugInfo ? "" : " no-debug");
    }
  }

  static Stream<Case> cases() {
    return Fixtures.discover().stream()
        .flatMap(
            f ->
                Fixtures.TARGET_RELEASES.stream()
                    .filter(f::supports)
                    .map(r -> new Case(f, r, true)));
  }

  /** Without a LocalVariableTable names and types of locals must be inferred. */
  static Stream<Case> withoutDebugInfo() {
    return Fixtures.discover().stream()
        .filter(f -> f.supports(17))
        // Generic locals lose their types without a LocalVariableTypeTable; that is not
        // recoverable.
        .filter(f -> !f.name().equals("p5-generics"))
        .map(f -> new Case(f, 17, false));
  }

  @ParameterizedTest
  @MethodSource("cases")
  void round_trip_preserves_behaviour(final Case c) {
    final RoundTrip.Outcome outcome =
        RoundTrip.verify(c.fixture(), c.release(), c.debugInfo(), new RadaDecompiler());
    assertThat(outcome.passed()).as(c.toString() + "\n" + outcome).isTrue();
  }

  @ParameterizedTest
  @MethodSource("withoutDebugInfo")
  void round_trip_without_debug_information_preserves_behaviour(final Case c) {
    final RoundTrip.Outcome outcome =
        RoundTrip.verify(c.fixture(), c.release(), c.debugInfo(), new RadaDecompiler());
    assertThat(outcome.passed()).as(c.toString() + "\n" + outcome).isTrue();
  }
}
