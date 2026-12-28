package dev.rada.printer;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Stmt;
import java.util.List;

/**
 * A class ready for printing: its IR plus the structured bodies and nested member classes.
 *
 * <p>enumConstants is null unless the class is an enum. forceStatic prints a member class as static
 * even though it needs an outer instance: its constructor then takes that instance explicitly.
 */
public record ClassUnit(
    ClassIr ir,
    String simpleName,
    int flags,
    List<MethodSource> methods,
    List<ClassUnit> nested,
    List<EnumConstant> enumConstants,
    boolean forceStatic) {
  public ClassUnit {
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
    enumConstants = enumConstants == null ? null : List.copyOf(enumConstants);
  }

  public ClassUnit(
      final ClassIr ir,
      final String simpleName,
      final int flags,
      final List<MethodSource> methods,
      final List<ClassUnit> nested) {
    this(ir, simpleName, flags, methods, nested, null, false);
  }

  public ClassUnit withNested(final List<ClassUnit> newNested) {
    return new ClassUnit(ir, simpleName, flags, methods, newNested, enumConstants, forceStatic);
  }

  /** body is the class body of a constant with its own methods, or null. */
  public record EnumConstant(String name, List<Expr> arguments, ClassUnit body) {
    public EnumConstant {
      arguments = List.copyOf(arguments);
    }
  }

  /**
   * body is null when the method has no code. failure is non-null when decompilation of the method
   * failed, in which case the body is replaced by a comment. The first hiddenParameters of the
   * descriptor are compiler-added and not printed; a compact constructor prints no parameter list.
   */
  public record MethodSource(
      ClassIr.MethodIr method,
      List<String> parameterNames,
      List<Stmt> body,
      String failure,
      int hiddenParameters,
      boolean compact) {
    public MethodSource(
        final ClassIr.MethodIr method,
        final List<String> parameterNames,
        final List<Stmt> body,
        final String failure) {
      this(method, parameterNames, body, failure, 0, false);
    }

    public MethodSource withBody(final List<Stmt> newBody) {
      return new MethodSource(method, parameterNames, newBody, failure, hiddenParameters, compact);
    }
  }
}
