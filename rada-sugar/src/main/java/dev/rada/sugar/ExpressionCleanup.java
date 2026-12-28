package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.util.List;

/** Small rewrites that undo what javac and the lifter spell out explicitly. */
public final class ExpressionCleanup {
  private ExpressionCleanup() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(
        body, block -> block.stream().map(ExpressionCleanup::statement).toList());
  }

  private static Stmt statement(final Stmt s) {
    final Stmt rewritten =
        Stmts.mapExpressions(s, e -> Exprs.transform(e, ExpressionCleanup::simplify));
    return switch (rewritten) {
      case Stmt.Assign a ->
          new Stmt.Assign(a.target(), dropWideningCast(a.value(), a.target().type()));
      case Stmt.Declare d when d.init() != null ->
          new Stmt.Declare(d.variable(), dropWideningCast(d.init(), d.variable().type()));
      default -> rewritten;
    };
  }

  private static Expr simplify(final Expr e) {
    if (e instanceof Binary b) {
      if (b.op() == BinaryOp.ADD
          && !b.type().equals(Types.STRING)
          && isNegativeConstant(b.right())) {
        return new Binary(BinaryOp.SUB, b.left(), negated((Literal) b.right()), b.type());
      }
      if (arithmetic(b.op())) {
        final Expr left = widenedOperand(b.left(), b.right());
        // the right operand is judged against the already simplified left one: if both casts went,
        // the operation would run in int instead of long
        final Expr right = widenedOperand(b.right(), left);
        if (left != b.left() || right != b.right()) {
          return new Binary(b.op(), left, right, b.type());
        }
      }
    }
    return e;
  }

  private static boolean arithmetic(final BinaryOp op) {
    return switch (op) {
      case ADD, SUB, MUL, DIV, REM, EQ, NE, LT, LE, GT, GE -> true;
      default -> false;
    };
  }

  /**
   * (long) x next to a long operand is the same as x: binary numeric promotion widens it anyway.
   */
  private static Expr widenedOperand(final Expr operand, final Expr other) {
    if (operand instanceof Cast c
        && isWidening(c.operand().type(), c.type())
        && c.type().equals(other.type())) {
      return c.operand();
    }
    return operand;
  }

  private static Expr dropWideningCast(final Expr value, final ClassDesc target) {
    if (value instanceof Cast c
        && c.type().equals(target)
        && isWidening(c.operand().type(), target)) {
      return c.operand();
    }
    return value;
  }

  private static boolean isWidening(final ClassDesc from, final ClassDesc to) {
    return Types.isNumeric(from) && Types.isNumeric(to) && rank(from) < rank(to);
  }

  private static int rank(final ClassDesc t) {
    if (t.equals(Types.DOUBLE)) {
      return 5;
    }
    if (t.equals(Types.FLOAT)) {
      return 4;
    }
    if (t.equals(Types.LONG)) {
      return 3;
    }
    return t.equals(Types.INT) ? 2 : 1;
  }

  private static boolean isNegativeConstant(final Expr e) {
    return e instanceof Literal l
        && (l.value() instanceof Integer i && i < 0 && i != Integer.MIN_VALUE
            || l.value() instanceof Long x && x < 0 && x != Long.MIN_VALUE);
  }

  private static Literal negated(final Literal l) {
    return l.value() instanceof Integer i
        ? new Literal(-i, l.type())
        : new Literal(-((Long) l.value()), l.type());
  }
}
