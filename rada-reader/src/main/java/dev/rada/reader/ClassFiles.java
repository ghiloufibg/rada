package dev.rada.reader;

import dev.rada.core.RadaClassReadException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;

public final class ClassFiles {
  private static final int MAGIC = 0xCAFEBABE;
  private static final int MIN_MAJOR = 45;
  private static final int MAX_MAJOR = ClassFile.latestMajorVersion();

  private ClassFiles() {}

  public static ClassModel parse(final ClassBytes input) {
    final byte[] bytes = input.bytes();
    validateHeader(input.origin(), bytes);
    try {
      return ClassFile.of().parse(bytes);
    } catch (final RuntimeException | LinkageError e) {
      throw new RadaClassReadException(
          "Corrupt class file " + input.origin() + ": " + e.getMessage(), e);
    }
  }

  private static void validateHeader(final String origin, final byte[] bytes) {
    if (bytes.length < 10) {
      throw new RadaClassReadException("Class file too short: " + origin);
    }
    final int magic =
        (bytes[0] & 0xFF) << 24
            | (bytes[1] & 0xFF) << 16
            | (bytes[2] & 0xFF) << 8
            | (bytes[3] & 0xFF);
    if (magic != MAGIC) {
      throw new RadaClassReadException("Not a class file (bad magic): " + origin);
    }
    final int major = (bytes[6] & 0xFF) << 8 | (bytes[7] & 0xFF);
    if (major < MIN_MAJOR || major > MAX_MAJOR) {
      throw new RadaClassReadException(
          "Unsupported class file version "
              + major
              + " in "
              + origin
              + " (supported "
              + MIN_MAJOR
              + ".."
              + MAX_MAJOR
              + ")");
    }
  }
}
