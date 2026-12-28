package dev.rada.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExceptionsTest {
  @Test
  void all_rada_exceptions_are_unchecked() {
    assertThat(new RadaClassReadException("x")).isInstanceOf(RuntimeException.class);
    assertThat(new RadaStructuringException("x")).isInstanceOf(RuntimeException.class);
    assertThat(new RadaTypeInferenceException("x")).isInstanceOf(RuntimeException.class);
    assertThat(new RadaPrintException("x")).isInstanceOf(RuntimeException.class);
  }

  @Test
  void cause_is_preserved() {
    final var cause = new IllegalStateException("boom");
    assertThat(new RadaClassReadException("x", cause)).hasCause(cause).hasMessage("x");
  }

  @Test
  void defaults_include_the_header() {
    assertThat(DecompilerOptions.defaults().includeHeader()).isTrue();
    assertThat(DecompilerOptions.defaults().withoutHeader().includeHeader()).isFalse();
  }
}
