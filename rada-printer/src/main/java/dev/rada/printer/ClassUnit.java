package dev.rada.printer;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.GenericType;
import dev.rada.ir.Stmt;
import dev.rada.ir.Variable;
import java.util.List;
import java.util.Map;

/**
 * A class ready for printing: its IR plus the structured bodies and nested member classes.
 *
 * <p>enumConstants is null unless the class is an enum. forceStatic prints a member class as static
 * even though it needs an outer instance: its constructor then takes that instance explicitly.
 * nonSealed marks a permitted subclass of a sealed type that is neither final nor sealed itself.
 * initializers holds the static initialiser expressions recovered from the class initialiser.
 */
public record ClassUnit(
    ClassIr ir,
    String simpleName,
    int flags,
    List<MethodSource> methods,
    List<ClassUnit> nested,
    List<EnumConstant> enumConstants,
    boolean forceStatic,
    boolean nonSealed,
    Map<String, Expr> initializers) {
  public ClassUnit {
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
    enumConstants = enumConstants == null ? null : List.copyOf(enumConstants);
    initializers = Map.copyOf(initializers);
  }

  public ClassUnit(
      final ClassIr ir,
      final String simpleName,
      final int flags,
      final List<MethodSource> methods,
      final List<ClassUnit> nested) {
    this(ir, simpleName, flags, methods, nested, null, false, false, Map.of());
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
   * genericTypes holds the declared generic types of the method's locals and parameters.
   */
  public record MethodSource(
      ClassIr.MethodIr method,
      List<String> parameterNames,
      List<Stmt> body,
      String failure,
      int hiddenParameters,
      boolean compact,
      Map<Variable, GenericType> genericTypes) {
    public MethodSource {
      genericTypes = Map.copyOf(genericTypes);
    }

    public MethodSource(
        final ClassIr.MethodIr method,
        final List<String> parameterNames,
        final List<Stmt> body,
        final String failure) {
      this(method, parameterNames, body, failure, 0, false, Map.of());
    }

    public MethodSource withBody(final List<Stmt> newBody) {
      return new MethodSource(
          method, parameterNames, newBody, failure, hiddenParameters, compact, genericTypes);
    }

    public MethodSource withGenericTypes(final Map<Variable, GenericType> types) {
      return new MethodSource(
          method, parameterNames, body, failure, hiddenParameters, compact, types);
    }
  }
}
