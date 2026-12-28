package dev.rada.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

final class ClassRunner {
  private ClassRunner() {}

  static String run(final Path classesDir) {
    try (final URLClassLoader loader =
        new URLClassLoader(
            new URL[] {classesDir.toUri().toURL()}, ClassRunner.class.getClassLoader())) {
      final Class<?> fixture = loader.loadClass("Fixture");
      return String.valueOf(fixture.getMethod("run").invoke(null));
    } catch (final MalformedURLException e) {
      throw new UncheckedIOException(e);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    } catch (final InvocationTargetException e) {
      return "THROWN " + e.getCause();
    } catch (final ReflectiveOperationException | LinkageError e) {
      return "UNRUNNABLE " + e;
    }
  }
}
