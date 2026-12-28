package dev.rada.reader;

import dev.rada.core.RadaClassReadException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads raw class files from a single .class file, a directory tree or a jar. */
public final class ClassInputs {
  private ClassInputs() {}

  public static List<ClassBytes> read(final Path input) {
    if (Files.isDirectory(input)) {
      return readDirectory(input);
    }
    final String name = input.getFileName().toString();
    if (name.endsWith(".jar") || name.endsWith(".zip")) {
      return readJar(input);
    }
    return List.of(readFile(input));
  }

  private static ClassBytes readFile(final Path file) {
    try {
      return new ClassBytes(file.toString(), Files.readAllBytes(file));
    } catch (final IOException e) {
      throw new RadaClassReadException("Cannot read " + file, e);
    }
  }

  private static List<ClassBytes> readDirectory(final Path directory) {
    try (final Stream<Path> walk = Files.walk(directory)) {
      return walk.filter(p -> p.toString().endsWith(".class"))
          .sorted()
          .map(ClassInputs::readFile)
          .toList();
    } catch (final IOException e) {
      throw new RadaClassReadException("Cannot walk " + directory, e);
    }
  }

  private static List<ClassBytes> readJar(final Path jar) {
    final List<ClassBytes> classes = new ArrayList<>();
    try (final ZipFile zip = new ZipFile(jar.toFile())) {
      final var entries = zip.entries();
      while (entries.hasMoreElements()) {
        final ZipEntry entry = entries.nextElement();
        if (!entry.getName().endsWith(".class") || entry.getName().startsWith("META-INF/")) {
          continue;
        }
        try (final InputStream in = zip.getInputStream(entry)) {
          classes.add(new ClassBytes(jar + "!" + entry.getName(), in.readAllBytes()));
        }
      }
    } catch (final IOException e) {
      throw new RadaClassReadException("Cannot read jar " + jar, e);
    }
    classes.sort((a, b) -> a.origin().compareTo(b.origin()));
    return List.copyOf(classes);
  }
}
