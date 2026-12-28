package dev.rada.types;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Folds compiler temporaries back into the expression that uses them when this cannot change the
 * order in which side effects happen.
 */
public final class TempInlining {
  private TempInlining() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    final List<Stmt> whole = body;
    return Stmts.mapAllBlocks(body, block -> inlineIn(block, whole));
  }

  private static List<Stmt> inlineIn(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = result.size() - 2; i >= 0; i--) {
      final Variable v;
      final Expr value;
      if (result.get(i) instanceof Stmt.Assign a && a.target() instanceof Var t) {
        v = t.variable();
        value = a.value();
      } else if (result.get(i) instanceof Stmt.Declare d && d.init() != null) {
        v = d.variable();
        value = d.init();
      } else {
        continue;
      }
      if (!isTemp(v)) {
        continue;
      }
      if (countMentions(whole, v) != 2 || Exprs.mentions(value, v)) {
        continue;
      }
      final Stmt next = result.get(i + 1);
      final Stmt rewritten = tryInline(next, v, value);
      if (rewritten != null) {
        result.set(i + 1, rewritten);
        result.remove(i);
      }
    }
    return result;
  }

  private static boolean isTemp(final Variable v) {
    return v.name().startsWith("tmp")
        || v.name().startsWith("stack")
        || v.name().startsWith("local");
  }

  private static int countMentions(final List<Stmt> whole, final Variable v) {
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
          if (s instanceof Stmt.Declare d && d.variable().equals(v)) {
            count.incrementAndGet();
          }
        });
    return count.get();
  }

  /** Returns next with v replaced by value, or null when that could reorder side effects. */
  public static Stmt tryInline(final Stmt next, final Variable v, final Expr value) {
    if (needsTargetType(value)) {
      return null;
    }
    final boolean singleEvaluation =
        switch (next) {
          case Stmt.Assign a -> true;
          case Stmt.ExprStmt e -> true;
          case Stmt.Return r -> true;
          case Stmt.Throw t -> true;
          case Stmt.Declare d -> true;
          case Stmt.If i -> true;
          case Stmt.Switch s -> true;
          default -> false;
        };
    if (!singleEvaluation) {
      return null;
    }
    final List<Expr> evaluated = new ArrayList<>();
    if (next instanceof Stmt.Assign a) {
      // Storing evaluates the operands of the target (array and index, or the object), but reads
      // nothing from it, so only those operands count as evaluated before the value.
      switch (a.target()) {
        case Expr.ArrayGet get -> {
          evaluated.add(get.array());
          evaluated.add(get.index());
        }
        case Expr.FieldGet field -> {
          if (field.target() != null) {
            evaluated.add(field.target());
          }
        }
        default -> {}
      }
      evaluated.add(a.value());
    } else {
      evaluated.addAll(Stmts.expressions(next));
    }
    if (!safeToInline(evaluated, v, value)) {
      return null;
    }
    return Stmts.mapExpressions(next, e -> replace(e, v, value));
  }

  /**
   * A lambda or method reference has no type of its own; it takes one from the variable it is
   * assigned to.
   */
  private static boolean needsTargetType(final Expr value) {
    return value instanceof Expr.Lambda
        || value instanceof Expr.LambdaExpr
        || value instanceof Expr.MethodRef;
  }

  /** Walks expressions in evaluation order; everything evaluated before the use must be pure. */
  private static boolean safeToInline(
      final List<Expr> evaluated, final Variable v, final Expr value) {
    final boolean valueIsTrivial = Exprs.isTrivial(value);
    final List<Object> order = new ArrayList<>();
    for (final Expr e : evaluated) {
      postOrder(e, order, false);
    }
    for (final Object node : order) {
      if (node instanceof Var u && u.variable().equals(v)) {
        return true;
      }
      if (node == MARKER) {
        if (!valueIsTrivial) {
          return false;
        }
        continue;
      }
      if (!isPureNode((Expr) node)) {
        return false;
      }
    }
    return false;
  }

  /** Placed in the evaluation order where a conditionally evaluated region begins. */
  private static final Object MARKER = new Object();

  private static boolean isPureNode(final Expr node) {
    return switch (node) {
      case Expr.Literal l -> true;
      case Var u -> true;
      case Expr.Binary b -> b.op() != BinaryOp.DIV && b.op() != BinaryOp.REM;
      case Expr.Unary u -> true;
      case Expr.Cast c -> c.type().isPrimitive();
      default -> false;
    };
  }

  private static void postOrder(final Expr e, final List<Object> out, final boolean conditional) {
    switch (e) {
      case Binary b when b.op() == BinaryOp.LAND || b.op() == BinaryOp.LOR -> {
        postOrder(b.left(), out, conditional);
        out.add(MARKER);
        postOrder(b.right(), out, true);
        out.add(b);
      }
      case Conditional c -> {
        postOrder(c.condition(), out, conditional);
        out.add(MARKER);
        postOrder(c.whenTrue(), out, true);
        postOrder(c.whenFalse(), out, true);
        out.add(c);
      }
      case Binary b -> {
        postOrder(b.left(), out, conditional);
        postOrder(b.right(), out, conditional);
        out.add(b);
      }
      case Expr.Unary u -> {
        postOrder(u.operand(), out, conditional);
        out.add(u);
      }
      case Expr.Cast c -> {
        postOrder(c.operand(), out, conditional);
        out.add(c);
      }
      case Expr.FieldGet f -> {
        if (f.target() != null) {
          postOrder(f.target(), out, conditional);
        }
        out.add(f);
      }
      case Expr.ArrayGet a -> {
        postOrder(a.array(), out, conditional);
        postOrder(a.index(), out, conditional);
        out.add(a);
      }
      case Expr.ArrayLength a -> {
        postOrder(a.array(), out, conditional);
        out.add(a);
      }
      case Expr.Call c -> {
        if (c.target() != null) {
          postOrder(c.target(), out, conditional);
        }
        c.args().forEach(a -> postOrder(a, out, conditional));
        out.add(c);
      }
      case Expr.New n -> {
        n.args().forEach(a -> postOrder(a, out, conditional));
        out.add(n);
      }
      case Expr.NewArray n -> {
        n.dimensions().forEach(a -> postOrder(a, out, conditional));
        out.add(n);
      }
      case Expr.ArrayLiteral n -> {
        n.elements().forEach(a -> postOrder(a, out, conditional));
        out.add(n);
      }
      case Expr.InstanceOf i -> {
        postOrder(i.operand(), out, conditional);
        out.add(i);
      }
      case Expr.MethodRef r -> {
        if (r.receiver() != null) {
          postOrder(r.receiver(), out, conditional);
        }
        out.add(r);
      }
      case Expr.Lambda l -> {
        l.captured().forEach(a -> postOrder(a, out, conditional));
        out.add(l);
      }
      case Expr.GenericCast g -> {
        postOrder(g.operand(), out, conditional);
        out.add(g);
      }
      default -> out.add(e);
    }
  }

  private static Expr replace(final Expr e, final Variable v, final Expr value) {
    return Exprs.transform(e, x -> x instanceof Var u && u.variable().equals(v) ? value : x);
  }
}
