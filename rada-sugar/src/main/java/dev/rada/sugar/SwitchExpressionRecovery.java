package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.SwitchExpr;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import dev.rada.types.TempInlining;
import java.util.ArrayList;
import java.util.List;

/**
 * A switch used as a value compiles to a switch statement whose arms store their result in one join
 * variable that a later statement reads; this turns it back into a switch expression.
 */
public final class SwitchExpressionRecovery {
  private SwitchExpressionRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, block -> recover(block, body));
  }

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = result.size() - 1; i >= 0; i--) {
      if (!(result.get(i) instanceof Stmt.Switch statement)) {
        continue;
      }
      final Stmt returned = returnedSwitch(statement, whole);
      if (returned != null) {
        result.set(i, returned);
        if (i > 0
            && result.get(i - 1) instanceof Stmt.Declare d
            && d.init() == null
            && d.variable().name().startsWith("stack")
            && !Stmts.mentions(result.subList(i, result.size()), d.variable())) {
          result.remove(i - 1);
        }
        continue;
      }
      if (i + 1 >= result.size()) {
        continue;
      }
      final Variable join = joinVariable(statement);
      if (join == null) {
        continue;
      }
      final List<SwitchExpr.Arm> arms = arms(statement, join);
      if (arms == null) {
        continue;
      }
      final long stores = arms.stream().filter(a -> a.value() != null).count();
      if (mentions(whole, join) != stores + 1) {
        continue;
      }
      final Expr value = new SwitchExpr(statement.selector(), arms, join.type());
      final Stmt rewritten = TempInlining.tryInline(result.get(i + 1), join, value);
      if (rewritten != null) {
        result.set(i + 1, rewritten);
        result.remove(i);
        if (i > 0
            && result.get(i - 1) instanceof Stmt.Declare d
            && d.variable().equals(join)
            && d.init() == null) {
          result.remove(i - 1);
        }
      }
    }
    return result;
  }

  /**
   * {@code return switch (x) {...}} compiles with every arm returning its own result: each arm ends
   * with {@code v = value; return v;} or throws.
   */
  private static Stmt returnedSwitch(final Stmt.Switch statement, final List<Stmt> whole) {
    Variable join = null;
    final List<SwitchExpr.Arm> arms = new ArrayList<>();
    int returns = 0;
    for (final Stmt.SwitchCase c : statement.cases()) {
      final List<Stmt> body = c.body();
      if (body.isEmpty()) {
        return null;
      }
      final Stmt last = body.get(body.size() - 1);
      if (last instanceof Stmt.Throw) {
        arms.add(new SwitchExpr.Arm(c.labels(), c.isDefault(), body, null));
        continue;
      }
      if (body.size() < 2
          || !(last instanceof Stmt.Return r)
          || !(r.value() instanceof Var returned)
          || !(body.get(body.size() - 2) instanceof Stmt.Assign a)
          || !a.target().equals(returned)
          || (join != null && !join.equals(returned.variable()))
          || !returned.variable().name().startsWith("stack")) {
        return null;
      }
      join = returned.variable();
      returns++;
      arms.add(
          new SwitchExpr.Arm(
              c.labels(), c.isDefault(), body.subList(0, body.size() - 2), a.value()));
    }
    if (join == null || mentions(whole, join) != 2L * returns) {
      return null;
    }
    // Arrow arms do not fall through, so a default that was laid out first can move to the end.
    arms.sort((x, y) -> Boolean.compare(x.isDefault(), y.isDefault()));
    return new Stmt.Return(new SwitchExpr(statement.selector(), arms, join.type()));
  }

  /** The variable every non-throwing arm ends by assigning. */
  private static Variable joinVariable(final Stmt.Switch statement) {
    Variable join = null;
    for (final Stmt.SwitchCase c : statement.cases()) {
      final List<Stmt> body = withoutTrailingBreak(c.body());
      if (body.isEmpty()) {
        return null;
      }
      final Stmt last = body.get(body.size() - 1);
      if (last instanceof Stmt.Assign a
          && a.target() instanceof Var v
          && v.variable().name().startsWith("stack")) {
        if (join != null && !join.equals(v.variable())) {
          return null;
        }
        join = v.variable();
      } else if (!(last instanceof Stmt.Throw)) {
        return null;
      }
    }
    return join;
  }

  private static List<SwitchExpr.Arm> arms(final Stmt.Switch statement, final Variable join) {
    final List<SwitchExpr.Arm> arms = new ArrayList<>();
    for (final Stmt.SwitchCase c : statement.cases()) {
      final List<Stmt> body = withoutTrailingBreak(c.body());
      final Stmt last = body.get(body.size() - 1);
      if (last instanceof Stmt.Assign a) {
        if (Stmts.mentions(body.subList(0, body.size() - 1), join)) {
          return null;
        }
        arms.add(
            new SwitchExpr.Arm(
                c.labels(), c.isDefault(), body.subList(0, body.size() - 1), a.value()));
      } else {
        arms.add(new SwitchExpr.Arm(c.labels(), c.isDefault(), body, null));
      }
    }
    return arms;
  }

  private static List<Stmt> withoutTrailingBreak(final List<Stmt> body) {
    if (!body.isEmpty() && body.get(body.size() - 1) instanceof Stmt.Break b && b.label() == null) {
      return body.subList(0, body.size() - 1);
    }
    return body;
  }

  private static long mentions(final List<Stmt> whole, final Variable v) {
    final long[] count = {0};
    Stmts.forEachStatement(
        whole,
        s -> {
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var u && u.variable().equals(v)) {
                    count[0]++;
                  }
                  return x;
                });
          }
        });
    return count[0];
  }
}
