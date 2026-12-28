package dev.rada.cli;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Stmt;
import dev.rada.printer.ClassUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * javac assigns the this$0 and val$x fields of inner classes before the call to the superclass
 * constructor. Source before Java 25 cannot do that, so the assignments move after the call; this
 * only differs if the superclass constructor calls an overridden method that reads those fields.
 */
final class ConstructorFixes {
  private ConstructorFixes() {}

  static ClassUnit.MethodSource apply(final ClassUnit.MethodSource source) {
    if (source.body() == null || !source.method().name().equals("<init>")) {
      return source;
    }
    final List<Stmt> body = source.body();
    final int call = indexOfConstructorCall(body);
    if (call <= 0) {
      return source;
    }
    final List<Stmt> before = new ArrayList<>();
    final List<Stmt> moved = new ArrayList<>();
    for (final Stmt s : body.subList(0, call)) {
      (isSyntheticFieldAssignment(s) ? moved : before).add(s);
    }
    if (moved.isEmpty()) {
      return source;
    }
    final List<Stmt> reordered = new ArrayList<>(before);
    reordered.add(body.get(call));
    reordered.addAll(moved);
    reordered.addAll(body.subList(call + 1, body.size()));
    return source.withBody(reordered);
  }

  private static int indexOfConstructorCall(final List<Stmt> body) {
    for (int i = 0; i < body.size(); i++) {
      if (body.get(i) instanceof Stmt.ExprStmt e
          && e.expr() instanceof Expr.Call c
          && (c.kind() == CallKind.SUPER_CONSTRUCTOR || c.kind() == CallKind.THIS_CONSTRUCTOR)) {
        return i;
      }
    }
    return -1;
  }

  private static boolean isSyntheticFieldAssignment(final Stmt s) {
    return s instanceof Stmt.Assign a
        && a.target() instanceof Expr.FieldGet f
        && f.target() != null
        && (f.name().startsWith("this$") || f.name().startsWith("val$"));
  }
}
