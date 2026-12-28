package dev.rada.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class Fixtures {
  static final List<Integer> TARGET_RELEASES = List.of(8, 11, 17, 21, 25);

  private static final Pattern MIN_RELEASE = Pattern.compile("^// min-release: (\\d+)");

  private Fixtures() {}

  record Fixture(String name, Path directory, int minRelease) {
    boolean supports(final int release) {
      return release >= minRelease;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  static List<Fixture> discover() {
    final Path root = fixturesRoot();
    try (final Stream<Path> dirs = Files.walk(root)) {
      return dirs.filter(d -> Files.exists(d.resolve("Fixture.java")))
          .sorted()
          .map(d -> new Fixture(root.relativize(d).toString().replace('\\', '/'), d, minRelease(d)))
          .toList();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static int minRelease(final Path directory) {
    try (final Stream<String> lines = Files.lines(directory.resolve("Fixture.java"))) {
      return lines
          .findFirst()
          .map(MIN_RELEASE::matcher)
          .filter(Matcher::find)
          .map(m -> Integer.parseInt(m.group(1)))
          .orElse(8);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Path fixturesRoot() {
    try {
      return Path.of(Fixtures.class.getResource("/fixtures").toURI());
    } catch (final URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }
}
