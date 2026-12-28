package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.TypePattern;
import dev.rada.ir.Expr.TypeSwitchIndex;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

/**
 * A pattern switch compiles to a switch on an index computed by {@code
 * SwitchBootstraps.typeSwitch}, preceded by a null check and a copy of the subject, with each case
 * starting by casting the subject into its binding. This folds that back into {@code case Type
 * name} labels.
 */
public final class PatternSwitchRecovery {
  private static final String MATCH_EXCEPTION = "Ljava/lang/MatchException;";

  private PatternSwitchRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, block -> recover(block, body));
  }

  private record Assigned(int index, Variable variable, Expr value) {}

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i < result.size(); i++) {
      if (!(result.get(i) instanceof Stmt.Switch sw)
          || !(sw.selector() instanceof TypeSwitchIndex index)
          || !(index.subject() instanceof Var subject)
          || !(index.restart() instanceof Var restart)) {
        continue;
      }
      final Assigned start = findAssignment(result, i, restart.variable());
      final Assigned copy = findAssignment(result, i, subject.variable());
      if (start == null
          || copy == null
          || !(start.value() instanceof Literal zero)
          || !Integer.valueOf(0).equals(zero.value())
          || mentions(whole, restart.variable()) != 2) {
        continue;
      }
      final List<Stmt.SwitchCase> cases = convert(sw, index, subject.variable());
      if (cases == null) {
        continue;
      }
      final long bindings =
          cases.stream()
              .flatMap(c -> c.labels().stream())
              .filter(l -> l instanceof TypePattern)
              .count();
      if (mentions(whole, subject.variable()) != 2 + bindings) {
        continue;
      }
      final List<Integer> remove = new ArrayList<>(List.of(start.index(), copy.index()));
      final int check = findNullCheck(result, copy);
      if (check >= 0) {
        remove.add(check);
      }
      result.set(i, new Stmt.Switch(copy.value(), cases));
      remove.stream()
          .sorted(java.util.Comparator.reverseOrder())
          .forEach(k -> result.remove((int) k));
      i = Math.max(-1, i - remove.size() - 1);
    }
    return result;
  }

  private static Assigned findAssignment(
      final List<Stmt> block, final int before, final Variable variable) {
    for (int k = before - 1; k >= Math.max(0, before - 5); k--) {
      if (block.get(k) instanceof Stmt.Assign a
          && a.target() instanceof Var v
          && v.variable().equals(variable)) {
        return new Assigned(k, variable, a.value());
      }
    }
    return null;
  }

  /** {@code Objects.requireNonNull(x)} directly in front of the copy of x. */
  private static int findNullCheck(final List<Stmt> block, final Assigned copy) {
    for (int k = copy.index() - 1; k >= Math.max(0, copy.index() - 2); k--) {
      if (block.get(k) instanceof Stmt.ExprStmt e
          && e.expr() instanceof Call c
          && c.name().equals("requireNonNull")
          && c.args().size() == 1
          && c.args().get(0).equals(copy.value())) {
        return k;
      }
    }
    return -1;
  }

  private static List<Stmt.SwitchCase> convert(
      final Stmt.Switch sw, final TypeSwitchIndex index, final Variable subject) {
    final List<Stmt.SwitchCase> cases = new ArrayList<>();
    for (final Stmt.SwitchCase c : sw.cases()) {
      if (c.isDefault()) {
        if (!isMatchException(c.body())) {
          cases.add(c);
        }
        continue;
      }
      if (c.labels().size() != 1 || !(c.labels().get(0) instanceof Literal key)) {
        return null;
      }
      final int k = (Integer) key.value();
      if (k == -1) {
        cases.add(
            new Stmt.SwitchCase(List.of(new Literal(null, Types.NULL_TYPE)), false, c.body()));
        continue;
      }
      if (k < 0
          || k >= index.labels().size()
          || !(index.labels().get(k) instanceof ClassDesc type)) {
        return null;
      }
      if (c.body().isEmpty()
          || !(c.body().get(0) instanceof Stmt.Assign bind)
          || !(bind.target() instanceof Var binding)
          || !(bind.value() instanceof Cast cast)
          || !cast.type().equals(type)
          || !new Var(subject).equals(cast.operand())) {
        return null;
      }
      Expr guard = null;
      int consumed = 1;
      if (c.body().size() > 1 && c.body().get(1) instanceof Stmt.Guard g) {
        guard = g.condition();
        consumed = 2;
      }
      cases.add(
          new Stmt.SwitchCase(
              List.of(new TypePattern(type, binding.variable(), guard)),
              false,
              c.body().subList(consumed, c.body().size())));
    }
    return cases;
  }

  private static boolean isMatchException(final List<Stmt> body) {
    return body.size() == 1
        && body.get(0) instanceof Stmt.Throw t
        && t.value() instanceof New n
        && n.type().descriptorString().equals(MATCH_EXCEPTION);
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
