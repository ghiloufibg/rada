package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code assert c : m} compiles to a test of the synthetic {@code $assertionsDisabled} flag
 * followed by a throw of {@code AssertionError}; this folds it back.
 */
public final class AssertRecovery {
  private static final String FLAG = "$assertionsDisabled";

  private AssertRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    final List<Stmt> withoutFlagInitialisation =
        Stmts.mapAllBlocks(
            body, block -> block.stream().filter(s -> !isFlagInitialisation(s)).toList());
    return Stmts.mapAllBlocks(withoutFlagInitialisation, AssertRecovery::recover);
  }

  private static boolean isFlagInitialisation(final Stmt s) {
    return s instanceof Stmt.Assign a && a.target() instanceof FieldGet f && f.name().equals(FLAG);
  }

  private static List<Stmt> recover(final List<Stmt> block) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i < result.size(); i++) {
      if (!(result.get(i) instanceof Stmt.If branch)) {
        continue;
      }
      final Expr condition = branch.condition();
      // if (!$assertionsDisabled && !c) throw new AssertionError(m);
      if (condition instanceof Binary and
          && and.op() == BinaryOp.LAND
          && isNegatedFlag(and.left())
          && branch.elseBranch().isEmpty()
          && isAssertionThrow(branch.thenBranch())) {
        result.set(i, new Stmt.Assert(Exprs.negate(and.right()), message(branch.thenBranch())));
        continue;
      }
      if (condition instanceof Binary or && or.op() == BinaryOp.LOR && isFlag(or.left())) {
        // if ($assertionsDisabled || c) { rest } throw new AssertionError(m);
        if (branch.elseBranch().isEmpty()
            && i + 1 < result.size()
            && result.get(i + 1) instanceof Stmt.Throw t
            && isAssertionThrow(List.of(t))) {
          final List<Stmt> replacement = new ArrayList<>();
          replacement.add(new Stmt.Assert(or.right(), message(List.of(t))));
          replacement.addAll(branch.thenBranch());
          result.remove(i + 1);
          result.remove(i);
          result.addAll(i, replacement);
          i += replacement.size() - 1;
        } else if (isAssertionThrow(branch.elseBranch())) {
          // if ($assertionsDisabled || c) { rest } else { throw new AssertionError(m); }
          final List<Stmt> replacement = new ArrayList<>();
          replacement.add(new Stmt.Assert(or.right(), message(branch.elseBranch())));
          replacement.addAll(branch.thenBranch());
          result.remove(i);
          result.addAll(i, replacement);
          i += replacement.size() - 1;
        }
      }
    }
    return result;
  }

  private static boolean isFlag(final Expr e) {
    return e instanceof FieldGet f && f.target() == null && f.name().equals(FLAG);
  }

  private static boolean isNegatedFlag(final Expr e) {
    return e instanceof Unary u && u.op() == UnaryOp.NOT && isFlag(u.operand());
  }

  private static boolean isAssertionThrow(final List<Stmt> statements) {
    return statements.size() == 1
        && statements.get(0) instanceof Stmt.Throw t
        && t.value() instanceof New n
        && n.type().descriptorString().equals("Ljava/lang/AssertionError;");
  }

  private static Expr message(final List<Stmt> statements) {
    final New created = (New) ((Stmt.Throw) statements.get(0)).value();
    return created.args().isEmpty() ? null : created.args().get(0);
  }
}
