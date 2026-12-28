package dev.rada.printer;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Stmt;
import java.util.List;

/** A class ready for printing: its IR plus the structured bodies and nested member classes. */
public record ClassUnit(
    ClassIr ir, String simpleName, int flags, List<MethodSource> methods, List<ClassUnit> nested) {
  public ClassUnit {
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
  }

  /**
   * body is null when the method has no code. failure is non-null when decompilation of the method
   * failed, in which case the body is replaced by a comment.
   */
  public record MethodSource(
      ClassIr.MethodIr method, List<String> parameterNames, List<Stmt> body, String failure) {}
}
