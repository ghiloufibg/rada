package dev.rada.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.rada.core.DecompilerOptions;
import dev.rada.core.RadaClassReadException;
import dev.rada.reader.ClassBytes;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DecompilerTest {
  /** A class whose second method uses an ldc constant kind the decompiler does not support. */
  private static byte[] classWithUnsupportedMethod() {
    final ClassDesc self = ClassDesc.of("demo.Partial");
    return ClassFile.of()
        .build(
            self,
            cb -> {
              cb.withFlags(ClassFile.ACC_PUBLIC);
              cb.withMethodBody(
                  "good",
                  MethodTypeDesc.of(ConstantDescs.CD_int),
                  ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                  code -> code.ldc(42).ireturn());
              cb.withMethodBody(
                  "bad",
                  MethodTypeDesc.of(ConstantDescs.CD_Object),
                  ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                  code -> code.ldc(MethodTypeDesc.of(ConstantDescs.CD_void)).areturn());
            });
  }

  @Test
  void a_failing_method_becomes_a_comment_and_the_rest_of_the_class_survives() {
    final Map<String, String> sources =
        new Decompiler(DecompilerOptions.defaults().withoutHeader())
            .decompile(List.of(new ClassBytes("partial", classWithUnsupportedMethod())));

    final String source = sources.get("demo/Partial.java");
    assertThat(source).contains("public static int good()").contains("return 42;");
    assertThat(source)
        .contains("public static Object bad()")
        .contains("// Rada: could not decompile this method")
        .contains("throw new UnsupportedOperationException");
  }

  @Test
  void fail_fast_rethrows_instead_of_degrading() {
    final var decompiler = new Decompiler(DecompilerOptions.defaults().withFailFast());
    assertThatThrownBy(
            () ->
                decompiler.decompile(
                    List.of(new ClassBytes("partial", classWithUnsupportedMethod()))))
        .isInstanceOf(dev.rada.core.RadaException.class)
        .hasMessageContaining("Unsupported constant");
  }

  @Test
  void a_corrupt_class_is_skipped_without_losing_the_others() throws IOException {
    final byte[] corrupt = classWithUnsupportedMethod();
    corrupt[1] = 0;
    final Map<String, String> sources =
        new Decompiler(DecompilerOptions.defaults())
            .decompile(
                List.of(
                    new ClassBytes("corrupt", corrupt),
                    new ClassBytes("ok", classWithUnsupportedMethod())));
    assertThat(sources).containsOnlyKeys("demo/Partial.java");
  }

  @Test
  void a_corrupt_class_aborts_in_fail_fast_mode() {
    final byte[] corrupt = classWithUnsupportedMethod();
    corrupt[1] = 0;
    assertThatThrownBy(
            () ->
                new Decompiler(DecompilerOptions.defaults().withFailFast())
                    .decompile(List.of(new ClassBytes("corrupt", corrupt))))
        .isInstanceOf(RadaClassReadException.class);
  }

  @Test
  void the_header_names_the_decompiler_version() {
    final Map<String, String> sources =
        new Decompiler(DecompilerOptions.defaults())
            .decompile(List.of(new ClassBytes("ok", classWithUnsupportedMethod())));
    assertThat(sources.get("demo/Partial.java")).startsWith("// Decompiled by Rada ");
  }

  @Test
  void command_line_writes_sources_to_the_output_directory(@TempDir final Path dir)
      throws IOException {
    final Path input = dir.resolve("in");
    Files.createDirectories(input.resolve("demo"));
    Files.write(input.resolve("demo/Partial.class"), classWithUnsupportedMethod());
    final int exit =
        new picocli.CommandLine(new Main())
            .execute("-o", dir.resolve("out").toString(), input.toString());
    assertThat(exit).isZero();
    assertThat(Files.readString(dir.resolve("out/demo/Partial.java"))).contains("class Partial");
  }

  @Test
  void command_line_reports_unreadable_input_with_a_non_zero_exit(@TempDir final Path dir) {
    final int exit =
        new picocli.CommandLine(new Main()).execute(dir.resolve("missing.class").toString());
    assertThat(exit).isEqualTo(1);
  }
}
