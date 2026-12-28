package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import dev.rada.types.TempInlining;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Turns the if/else that assigns one join variable on both sides, followed by a single use, back
 * into a conditional expression.
 */
public final class TernaryRecovery {
  private TernaryRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, block -> recover(block, body));
  }

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = result.size() - 2; i >= 0; i--) {
      if (!(result.get(i) instanceof Stmt.If branch)) {
        continue;
      }
      final Variable v = joinVariable(branch);
      if (v == null) {
        continue;
      }
      final Expr value = valueOf(branch, v);
      if (value == null || mentions(whole, v) != leaves(branch) + 1) {
        continue;
      }
      final Stmt rewritten = TempInlining.tryInline(result.get(i + 1), v, value);
      if (rewritten != null) {
        result.set(i + 1, rewritten);
        result.remove(i);
      }
    }
    return result;
  }

  private static Variable joinVariable(final Stmt.If branch) {
    if (branch.thenBranch().size() != 1 || branch.elseBranch().size() != 1) {
      return null;
    }
    final Variable fromThen = target(branch.thenBranch().get(0));
    final Variable fromElse = target(branch.elseBranch().get(0));
    return fromThen != null && fromThen.equals(fromElse) ? fromThen : null;
  }

  private static Variable target(final Stmt s) {
    if (s instanceof Stmt.Assign a
        && a.target() instanceof Var v
        && v.variable().name().startsWith("stack")) {
      return v.variable();
    }
    if (s instanceof Stmt.If nested) {
      return joinVariable(nested);
    }
    return null;
  }

  private static Expr valueOf(final Stmt.If branch, final Variable v) {
    final Expr whenTrue = armValue(branch.thenBranch(), v);
    final Expr whenFalse = armValue(branch.elseBranch(), v);
    if (whenTrue == null || whenFalse == null) {
      return null;
    }
    return new Conditional(
        branch.condition(), whenTrue, whenFalse, commonType(whenTrue, whenFalse));
  }

  private static Expr armValue(final List<Stmt> arm, final Variable v) {
    if (arm.size() != 1) {
      return null;
    }
    return switch (arm.get(0)) {
      case Stmt.Assign a when a.target() instanceof Var t && t.variable().equals(v) -> a.value();
      case Stmt.If nested -> valueOf(nested, v);
      default -> null;
    };
  }

  private static ClassDesc commonType(final Expr a, final Expr b) {
    if (a.type().equals(b.type())) {
      return a.type();
    }
    if (a.type().equals(Types.NULL_TYPE)) {
      return b.type();
    }
    if (b.type().equals(Types.NULL_TYPE)) {
      return a.type();
    }
    if (Types.isIntLike(a.type()) && Types.isIntLike(b.type())) {
      return Types.INT;
    }
    if (Types.isNumeric(a.type()) && Types.isNumeric(b.type())) {
      for (final ClassDesc wider : List.of(Types.DOUBLE, Types.FLOAT, Types.LONG)) {
        if (a.type().equals(wider) || b.type().equals(wider)) {
          return wider;
        }
      }
      return Types.INT;
    }
    return Types.OBJECT;
  }

  private static int leaves(final Stmt.If branch) {
    return leaves(branch.thenBranch()) + leaves(branch.elseBranch());
  }

  private static int leaves(final List<Stmt> arm) {
    return arm.get(0) instanceof Stmt.If nested ? leaves(nested) : 1;
  }

  private static int mentions(final List<Stmt> whole, final Variable v) {
    final AtomicInteger count = new AtomicInteger();
    Stmts.forEachStatement(
        whole,
        s -> {
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var u && u.variable().equals(v)) {
                    count.incrementAndGet();
                  }
                  return x;
                });
          }
        });
    return count.get();
  }
}
