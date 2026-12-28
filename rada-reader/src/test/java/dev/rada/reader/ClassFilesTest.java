package dev.rada.reader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.rada.core.RadaClassReadException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClassFilesTest {
  private static byte[] ownClassBytes() throws IOException {
    try (final InputStream in = ClassFilesTest.class.getResourceAsStream("ClassFilesTest.class")) {
      return in.readAllBytes();
    }
  }

  @Test
  void parses_a_valid_class() throws IOException {
    final var model = ClassFiles.parse(new ClassBytes("self", ownClassBytes()));
    assertThat(model.thisClass().asInternalName()).isEqualTo("dev/rada/reader/ClassFilesTest");
  }

  @Test
  void rejects_bad_magic() throws IOException {
    final byte[] bytes = ownClassBytes();
    bytes[0] = 0;
    assertThatThrownBy(() -> ClassFiles.parse(new ClassBytes("bad", bytes)))
        .isInstanceOf(RadaClassReadException.class)
        .hasMessageContaining("bad magic");
  }

  @Test
  void rejects_truncated_file() {
    assertThatThrownBy(() -> ClassFiles.parse(new ClassBytes("short", new byte[] {1, 2, 3})))
        .isInstanceOf(RadaClassReadException.class)
        .hasMessageContaining("too short");
  }

  @Test
  void rejects_unsupported_future_version() throws IOException {
    final byte[] bytes = ownClassBytes();
    bytes[6] = 0x7f;
    assertThatThrownBy(() -> ClassFiles.parse(new ClassBytes("future", bytes)))
        .isInstanceOf(RadaClassReadException.class)
        .hasMessageContaining("Unsupported class file version");
  }

  @Test
  void rejects_corrupt_constant_pool() throws IOException {
    final byte[] bytes = ownClassBytes();
    final byte[] corrupt = java.util.Arrays.copyOf(bytes, 60);
    assertThatThrownBy(() -> ClassFiles.parse(new ClassBytes("corrupt", corrupt)))
        .isInstanceOf(RadaClassReadException.class);
  }

  @Test
  void reads_classes_from_directory_and_jar(@TempDir final Path dir) throws IOException {
    final byte[] bytes = ownClassBytes();
    Files.createDirectories(dir.resolve("a/b"));
    Files.write(dir.resolve("a/b/One.class"), bytes);
    Files.writeString(dir.resolve("a/readme.txt"), "ignored");
    assertThat(ClassInputs.read(dir)).hasSize(1);
    assertThat(ClassInputs.read(dir.resolve("a/b/One.class"))).hasSize(1);

    final Path jar = dir.resolve("x.jar");
    final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (final ZipOutputStream zip = new ZipOutputStream(buffer)) {
      for (final String name : List.of("p/Two.class", "META-INF/skip.class", "notes.txt")) {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
      }
    }
    Files.write(jar, buffer.toByteArray());
    assertThat(ClassInputs.read(jar)).hasSize(1);
  }

  @Test
  void missing_input_reports_a_read_error(@TempDir final Path dir) {
    assertThatThrownBy(() -> ClassInputs.read(dir.resolve("absent.class")))
        .isInstanceOf(RadaClassReadException.class);
    assertThatThrownBy(() -> ClassInputs.read(dir.resolve("absent.jar")))
        .isInstanceOf(RadaClassReadException.class);
  }
}
