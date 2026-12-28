package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.StatementCopies;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;

/**
 * Recovers {@code synchronized} blocks and try-with-resources statements, which javac compiles into
 * monitor instructions and nested try statements with a fixed shape.
 */
public final class TryRecovery {
  private TryRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, TryRecovery::recover);
  }

  private static List<Stmt> recover(final List<Stmt> block) {
    List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i < result.size(); i++) {
      if (result.get(i) instanceof Stmt.Try t) {
        final Stmt.Try merged = mergeNested(t);
        if (merged != t) {
          result.set(i, merged);
        }
        if (recoverResources(result, i)) {
          i = Math.max(-1, i - 2);
          continue;
        }
      }
    }
    result = recoverSynchronized(result);
    return result;
  }

  // ---- synchronized ---------------------------------------------------------------------------

  private static List<Stmt> recoverSynchronized(final List<Stmt> block) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int m = 1; m + 1 < result.size(); m++) {
      if (!(result.get(m) instanceof Stmt.MonitorEnter enter)
          || !(result.get(m + 1) instanceof Stmt.Try t)
          || !(result.get(m - 1) instanceof Stmt.Assign saved)
          || !(saved.target() instanceof Var savedVariable)
          || !saved.value().equals(enter.lock())) {
        continue;
      }
      if (!t.catches().isEmpty()
          || !t.resources().isEmpty()
          || t.finallyBlock() == null
          || t.finallyBlock().size() != 1
          || !(t.finallyBlock().get(0) instanceof Stmt.MonitorExit exit)
          || !exit.lock().equals(new Var(savedVariable.variable()))) {
        continue;
      }
      Expr lock = enter.lock();
      int first = m - 1;
      if (lock instanceof Var lockVariable
          && lockVariable.variable().name().startsWith("tmp")
          && m >= 2
          && result.get(m - 2) instanceof Stmt.Assign source
          && source.target().equals(lock)
          && mentions(result, lockVariable.variable()) == 3) {
        lock = source.value();
        first = m - 2;
      }
      final Stmt.Synchronized block1 = new Stmt.Synchronized(lock, t.body());
      for (int k = first; k <= m + 1; k++) {
        result.remove(first);
      }
      result.add(first, block1);
      m = first;
    }
    return result;
  }

  private static int mentions(final List<Stmt> statements, final Variable v) {
    final int[] count = {0};
    Stmts.forEachStatement(
        statements,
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

  // ---- try-with-resources ---------------------------------------------------------------------

  /**
   * javac: {@code r = init; try { body; close } catch (Throwable t) { try { r.close() } catch
   * (Throwable x) { t.addSuppressed(x) } throw t; }}, with the close also copied before each exit.
   */
  private static boolean recoverResources(final List<Stmt> block, final int index) {
    final Stmt.Try t = (Stmt.Try) block.get(index);
    if (index == 0
        || !t.resources().isEmpty()
        || t.finallyBlock() != null
        || t.catches().size() != 1) {
      return false;
    }
    final Stmt.CatchClause clause = t.catches().get(0);
    if (!clause.types().equals(List.of(ConstantDescs.CD_Throwable)) || clause.body().size() != 2) {
      return false;
    }
    if (!(clause.body().get(1) instanceof Stmt.Throw rethrow)
        || !rethrow.value().equals(new Var(clause.variable()))) {
      return false;
    }
    Stmt closing = clause.body().get(0);
    boolean nullChecked = false;
    if (closing instanceof Stmt.If check
        && check.elseBranch().isEmpty()
        && check.thenBranch().size() == 1) {
      nullChecked = true;
      closing = check.thenBranch().get(0);
    }
    final Variable resource = guardedClose(closing, clause.variable());
    if (resource == null) {
      return false;
    }
    if (!(block.get(index - 1) instanceof Stmt.Assign init)
        || !init.target().equals(new Var(resource))
        || resource.parameter()) {
      return false;
    }
    final Stmt closeCall = new Stmt.ExprStmt(close(resource));
    final List<Stmt> copy =
        nullChecked
            ? List.of(
                new Stmt.If(
                    new Binary(
                        BinaryOp.NE,
                        new Var(resource),
                        new Literal(null, dev.rada.ir.Types.NULL_TYPE),
                        dev.rada.ir.Types.BOOLEAN),
                    List.of(closeCall),
                    List.of()))
            : List.of(closeCall);
    final List<Stmt> body = StatementCopies.strip(t.body(), copy);
    block.set(
        index,
        new Stmt.Try(List.of(new Stmt.Declare(resource, init.value())), body, List.of(), null));
    block.remove(index - 1);
    return true;
  }

  /** {@code try { r.close() } catch (Throwable x) { t.addSuppressed(x) }}; returns r. */
  private static Variable guardedClose(final Stmt statement, final Variable primary) {
    if (!(statement instanceof Stmt.Try inner)
        || !inner.resources().isEmpty()
        || inner.finallyBlock() != null
        || inner.body().size() != 1
        || inner.catches().size() != 1) {
      return null;
    }
    final Stmt.CatchClause suppressed = inner.catches().get(0);
    if (!suppressed.types().equals(List.of(ConstantDescs.CD_Throwable))
        || suppressed.body().size() != 1
        || !(suppressed.body().get(0) instanceof Stmt.ExprStmt add)
        || !(add.expr() instanceof Call addCall)
        || !addCall.name().equals("addSuppressed")
        || !new Var(primary).equals(addCall.target())
        || !addCall.args().equals(List.of(new Var(suppressed.variable())))) {
      return null;
    }
    if (inner.body().get(0) instanceof Stmt.ExprStmt call
        && call.expr() instanceof Call closeCall
        && closeCall.name().equals("close")
        && closeCall.target() instanceof Var resource) {
      return resource.variable();
    }
    return null;
  }

  private static Call close(final Variable resource) {
    return new Call(
        CallKind.VIRTUAL,
        new Var(resource),
        resource.type(),
        "close",
        java.lang.constant.MethodTypeDesc.of(ConstantDescs.CD_void),
        List.of());
  }

  /** {@code try (a) { try (b) { x } }} is {@code try (a; b) { x }}; also with a catch around. */
  private static Stmt.Try mergeNested(final Stmt.Try outer) {
    if (outer.body().size() != 1 || !(outer.body().get(0) instanceof Stmt.Try inner)) {
      return outer;
    }
    if (inner.resources().isEmpty() || !inner.catches().isEmpty() || inner.finallyBlock() != null) {
      return outer;
    }
    if (outer.resources().isEmpty()) {
      return new Stmt.Try(inner.resources(), inner.body(), outer.catches(), outer.finallyBlock());
    }
    if (outer.catches().isEmpty() && outer.finallyBlock() == null) {
      final List<Stmt> resources = new ArrayList<>(outer.resources());
      resources.addAll(inner.resources());
      return new Stmt.Try(resources, inner.body(), List.of(), null);
    }
    return outer;
  }
}
