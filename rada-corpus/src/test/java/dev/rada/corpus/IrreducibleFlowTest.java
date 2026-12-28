package dev.rada.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IrreducibleFlowTest {
  /**
   * Builds a loop with two entry points, which no Java loop statement can express: after the
   * initial test control may enter the A/B cycle at A or at B.
   */
  private static byte[] twoEntryLoop() {
    return ClassFile.of()
        .build(
            ClassDesc.of("Fixture"),
            cb -> {
              cb.withFlags(ClassFile.ACC_PUBLIC);
              cb.withMethodBody(
                  "run",
                  MethodTypeDesc.of(ConstantDescs.CD_String),
                  ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                  code -> {
                    final Label a = code.newLabel();
                    final Label b = code.newLabel();
                    final Label end = code.newLabel();
                    code.bipush(3).istore(0);
                    code.iload(0).ifeq(b);
                    code.labelBinding(a);
                    code.iinc(0, 1);
                    code.iload(0).bipush(10).if_icmplt(b);
                    code.goto_(end);
                    code.labelBinding(b);
                    code.iinc(0, 2);
                    code.iload(0).bipush(20).if_icmplt(a);
                    code.labelBinding(end);
                    code.iload(0)
                        .invokestatic(
                            ConstantDescs.CD_String,
                            "valueOf",
                            MethodTypeDesc.of(ConstantDescs.CD_String, ConstantDescs.CD_int))
                        .areturn();
                  });
            });
  }

  /** The same two-entry loop, now protected by a catch-all handler that returns "caught". */
  private static byte[] twoEntryLoopWithHandler() {
    return ClassFile.of()
        .build(
            ClassDesc.of("Fixture"),
            cb -> {
              cb.withFlags(ClassFile.ACC_PUBLIC);
              cb.withMethodBody(
                  "run",
                  MethodTypeDesc.of(ConstantDescs.CD_String),
                  ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                  code -> {
                    final Label a = code.newLabel();
                    final Label b = code.newLabel();
                    final Label end = code.newLabel();
                    final Label handler = code.newLabel();
                    code.bipush(3).istore(0);
                    code.iload(0).ifeq(b);
                    code.labelBinding(a);
                    code.iinc(0, 1);
                    code.iload(0).bipush(10).if_icmplt(b);
                    code.goto_(end);
                    code.labelBinding(b);
                    code.iinc(0, 2);
                    code.iload(0).bipush(20).if_icmplt(a);
                    code.labelBinding(end);
                    code.iload(0)
                        .invokestatic(
                            ConstantDescs.CD_String,
                            "valueOf",
                            MethodTypeDesc.of(ConstantDescs.CD_String, ConstantDescs.CD_int))
                        .areturn();
                    code.labelBinding(handler);
                    code.astore(1).ldc("caught").areturn();
                    code.exceptionCatchAll(a, end, handler);
                  });
            });
  }

  @Test
  void a_method_with_handlers_that_cannot_be_structured_is_reported_not_miscompiled(
      @TempDir final Path dir) throws IOException {
    Files.write(dir.resolve("Fixture.class"), twoEntryLoopWithHandler());
    final String source = new RadaDecompiler().decompile(dir).get("Fixture.java");
    assertThat(source)
        .contains("could not decompile this method")
        .doesNotContain("dispatch")
        .doesNotContain("goto");
  }

  @Test
  void irreducible_control_flow_falls_back_to_a_dispatch_loop_that_behaves_the_same(
      @TempDir final Path dir) throws IOException {
    final Path original = dir.resolve("original");
    Files.createDirectories(original);
    Files.write(original.resolve("Fixture.class"), twoEntryLoop());
    final String expected = ClassRunner.run(original);

    final Map<String, String> sources = new RadaDecompiler().decompile(original);
    assertThat(sources.get("Fixture.java")).contains("dispatch").doesNotContain("goto");

    final Path sourceDir = dir.resolve("src");
    Files.createDirectories(sourceDir);
    Files.writeString(sourceDir.resolve("Fixture.java"), sources.get("Fixture.java"));
    final Path recompiled = dir.resolve("recompiled");
    final JavaCompilation.Result result = JavaCompilation.compile(sourceDir, recompiled, 25, true);
    assertThat(result.success()).as(result.diagnostics() + "\n" + sources).isTrue();
    assertThat(ClassRunner.run(recompiled)).isEqualTo(expected);
  }
}
