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

  @ParameterizedTest
  @MethodSource("cases")
  void round_trip_preserves_behaviour(final Case c) {
    final RoundTrip.Outcome outcome =
        RoundTrip.verify(c.fixture(), c.release(), c.debugInfo(), new RadaDecompiler());
    assertThat(outcome.passed()).as(c.toString() + "\n" + outcome).isTrue();
  }
}
