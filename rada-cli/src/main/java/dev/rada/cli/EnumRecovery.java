package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Flags;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import dev.rada.printer.ClassUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * An enum is a class whose constants are created one by one in the static initializer, with the
 * constant's name and ordinal as two leading constructor arguments, followed by a $VALUES array and
 * compiler-written values() and valueOf(String) methods.
 */
final class EnumRecovery {
  /** The two parameters javac adds to every enum constructor: the name and the ordinal. */
  private static final int HIDDEN_PARAMETERS = 2;

  record Result(
      List<ClassUnit.EnumConstant> constants,
      List<ClassUnit.MethodSource> methods,
      Set<String> bodyClasses) {}

  private EnumRecovery() {}

  static Result recover(
      final ClassIr ir,
      final List<ClassUnit.MethodSource> methods,
      final Function<String, ClassUnit> bodyUnit) {
    final List<ClassUnit.EnumConstant> constants = new ArrayList<>();
    final Set<String> bodyClasses = new HashSet<>();
    final List<ClassUnit.MethodSource> result = new ArrayList<>();

    for (final ClassUnit.MethodSource source : methods) {
      final ClassIr.MethodIr m = source.method();
      if (isGenerated(ir, m)) {
        continue;
      }
      if (m.name().equals("<init>")) {
        result.add(hideNameAndOrdinal(source));
      } else if (m.name().equals("<clinit>") && source.body() != null) {
        result.add(
            source.withBody(extractConstants(ir, source.body(), constants, bodyClasses, bodyUnit)));
      } else {
        result.add(source);
      }
    }
    return new Result(constants, result, bodyClasses);
  }

  private static boolean isGenerated(final ClassIr ir, final ClassIr.MethodIr m) {
    final String enumType = ir.type().descriptorString();
    if (m.name().equals("values") && m.descriptor().descriptorString().equals("()[" + enumType)) {
      return true;
    }
    return m.name().equals("valueOf")
        && m.descriptor().descriptorString().equals("(Ljava/lang/String;)" + enumType);
  }

  private static List<Stmt> extractConstants(
      final ClassIr ir,
      final List<Stmt> body,
      final List<ClassUnit.EnumConstant> constants,
      final Set<String> bodyClasses,
      final Function<String, ClassUnit> bodyUnit) {
    final List<String> names =
        ir.fields().stream()
            .filter(f -> Flags.has(f.flags(), Flags.ENUM))
            .map(f -> f.name())
            .toList();
    int index = 0;
    for (final String name : names) {
      if (index >= body.size()
          || !(body.get(index) instanceof Stmt.Assign a)
          || !(a.target() instanceof Expr.FieldGet f)
          || !f.name().equals(name)
          || !(a.value() instanceof Expr.New created)
          || created.args().size() < HIDDEN_PARAMETERS
          || !(created.args().get(0) instanceof Expr.Literal label)
          || !name.equals(label.value())) {
        break;
      }
      ClassUnit bodyClass = null;
      if (!created.type().equals(ir.type())) {
        final String internal = Types.internalName(created.type());
        bodyClasses.add(internal);
        bodyClass = bodyUnit.apply(internal);
      }
      constants.add(
          new ClassUnit.EnumConstant(
              name, created.args().subList(HIDDEN_PARAMETERS, created.args().size()), bodyClass));
      index++;
    }
    return body.subList(index, body.size()).stream().filter(s -> !isValuesAssignment(s)).toList();
  }

  private static boolean isValuesAssignment(final Stmt s) {
    return s instanceof Stmt.Assign a
        && a.target() instanceof Expr.FieldGet f
        && f.name().equals("$VALUES");
  }

  private static ClassUnit.MethodSource hideNameAndOrdinal(final ClassUnit.MethodSource source) {
    List<Stmt> body = source.body();
    if (body != null) {
      body =
          body.stream()
              .filter(s -> !isEnumSuperCall(s))
              .map(EnumRecovery::dropHiddenArguments)
              .toList();
    }
    return new ClassUnit.MethodSource(
        source.method(),
        source.parameterNames(),
        body,
        source.failure(),
        HIDDEN_PARAMETERS,
        false,
        source.genericTypes());
  }

  private static boolean isEnumSuperCall(final Stmt s) {
    return s instanceof Stmt.ExprStmt e
        && e.expr() instanceof Expr.Call c
        && c.kind() == CallKind.SUPER_CONSTRUCTOR
        && c.owner().descriptorString().equals("Ljava/lang/Enum;");
  }

  /** this(name, ordinal, x) is written this(x). */
  private static Stmt dropHiddenArguments(final Stmt s) {
    if (s instanceof Stmt.ExprStmt e
        && e.expr() instanceof Expr.Call c
        && c.kind() == CallKind.THIS_CONSTRUCTOR
        && c.args().size() >= HIDDEN_PARAMETERS) {
      return new Stmt.ExprStmt(
          new Expr.Call(
              c.kind(),
              c.target(),
              c.owner(),
              c.name(),
              c.descriptor(),
              c.args().subList(HIDDEN_PARAMETERS, c.args().size())));
    }
    return s;
  }
}
