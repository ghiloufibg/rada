package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.List;

/**
 * Rewrites {@code init; while (cond) { body; update; }} into a for loop. It runs after declarations
 * are placed, so the initialisers are declarations or plain assignments right before the loop.
 */
public final class ForLoopRecovery {
  private ForLoopRecovery() {}

  /** A loop split into the parts a for statement needs; updates are not yet separated for while. */
  private record Parts(Expr condition, List<Stmt> body, List<Stmt> updates, boolean hasUpdates) {}

  private record Recovered(Stmt statement, int inits) {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, ForLoopRecovery::recover);
  }

  private static List<Stmt> recover(final List<Stmt> block) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 1; i < result.size(); i++) {
      final Stmt s = result.get(i);
      final Stmt loop = s instanceof Stmt.Labeled l && l.body().size() == 1 ? l.body().get(0) : s;
      final Parts parts = partsOf(loop);
      if (parts == null) {
        continue;
      }
      final Recovered recovered = tryFor(result, i, parts);
      if (recovered == null) {
        continue;
      }
      final int removed = recovered.inits();
      for (int k = 0; k < removed; k++) {
        result.remove(i - removed);
      }
      i -= removed;
      result.set(
          i,
          s instanceof Stmt.Labeled l
              ? new Stmt.Labeled(l.label(), List.of(recovered.statement()))
              : recovered.statement());
    }
    return result;
  }

  private static Parts partsOf(final Stmt loop) {
    if (loop instanceof Stmt.While w && !containsContinue(w.body())) {
      return new Parts(w.condition(), w.body(), List.of(), false);
    }
    if (loop instanceof Stmt.For f && f.init().isEmpty() && f.condition() != null) {
      return new Parts(f.condition(), f.body(), f.update(), true);
    }
    return null;
  }

  private static Recovered tryFor(final List<Stmt> block, final int loopIndex, final Parts parts) {
    final List<Stmt> body = parts.body();
    final int maxUpdates = parts.hasUpdates() ? parts.updates().size() : trailingUpdates(body);
    for (int count = maxUpdates; count >= 1; count--) {
      final List<Stmt> updateStatements =
          parts.hasUpdates() ? parts.updates() : body.subList(body.size() - count, body.size());
      final List<Variable> variables = new ArrayList<>();
      for (final Stmt u : updateStatements) {
        final Variable v = updatedVariable(u);
        if (v == null) {
          variables.clear();
          break;
        }
        variables.add(v);
      }
      if (variables.isEmpty() || variables.stream().distinct().count() != variables.size()) {
        if (parts.hasUpdates()) {
          return null;
        }
        continue;
      }
      final List<Stmt> inits = findInits(block, loopIndex, variables);
      if (inits == null
          || !usedInCondition(parts.condition(), variables)
          || escapes(block, loopIndex, inits)) {
        if (parts.hasUpdates()) {
          return null;
        }
        continue;
      }
      final List<Stmt> newBody = parts.hasUpdates() ? body : body.subList(0, body.size() - count);
      if (declaresDifferentTypes(inits)) {
        // `for (long a = 1, int b = 2; ...)` is not Java: one declaration has one type
        if (parts.hasUpdates()) {
          return null;
        }
        continue;
      }
      if (updatesUseBodyDeclarations(updateStatements, newBody)) {
        // `for (...; ...; i += f(x))` cannot see an `x` declared inside the body
        if (parts.hasUpdates()) {
          return null;
        }
        continue;
      }
      return new Recovered(
          new Stmt.For(inits, parts.condition(), updateStatements, newBody), inits.size());
    }
    return null;
  }

  private static boolean declaresDifferentTypes(final List<Stmt> inits) {
    final List<java.lang.constant.ClassDesc> types =
        inits.stream()
            .filter(s -> s instanceof Stmt.Declare)
            .map(s -> ((Stmt.Declare) s).variable().type())
            .distinct()
            .toList();
    final boolean mixesAssignments = inits.stream().anyMatch(s -> !(s instanceof Stmt.Declare));
    return types.size() > 1 || (!types.isEmpty() && mixesAssignments);
  }

  private static boolean updatesUseBodyDeclarations(
      final List<Stmt> updates, final List<Stmt> body) {
    final List<Variable> declared = new ArrayList<>();
    Stmts.forEachStatement(
        body,
        s -> {
          if (s instanceof Stmt.Declare d) {
            declared.add(d.variable());
          }
        });
    return declared.stream().anyMatch(v -> Stmts.mentions(updates, v));
  }

  private static int trailingUpdates(final List<Stmt> body) {
    int updates = 0;
    while (updates < body.size() && updatedVariable(body.get(body.size() - 1 - updates)) != null) {
      updates++;
    }
    return updates;
  }

  private static boolean usedInCondition(final Expr condition, final List<Variable> variables) {
    return variables.stream().anyMatch(v -> Exprs.mentions(condition, v));
  }

  /** The statements right before the loop that initialise exactly the updated variables. */
  private static List<Stmt> findInits(
      final List<Stmt> block, final int loopIndex, final List<Variable> variables) {
    final List<Stmt> found = new ArrayList<>();
    final List<Variable> remaining = new ArrayList<>(variables);
    int index = loopIndex - 1;
    while (!remaining.isEmpty() && index >= 0) {
      final Variable v = initialised(block.get(index));
      if (v == null || !remaining.remove(v)) {
        return null;
      }
      found.add(0, block.get(index));
      index--;
    }
    return remaining.isEmpty() ? found : null;
  }

  private static Variable initialised(final Stmt s) {
    if (s instanceof Stmt.Declare d && d.init() != null) {
      return d.variable();
    }
    if (s instanceof Stmt.Assign a && a.target() instanceof Var v) {
      return v.variable();
    }
    return null;
  }

  /** A variable declared by the for-init must not be needed after the loop. */
  private static boolean escapes(
      final List<Stmt> block, final int loopIndex, final List<Stmt> inits) {
    for (final Stmt init : inits) {
      if (init instanceof Stmt.Declare d) {
        for (int i = loopIndex + 1; i < block.size(); i++) {
          if (Stmts.mentions(block.get(i), d.variable())) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private static Variable updatedVariable(final Stmt s) {
    if (s instanceof Stmt.Assign a && a.target() instanceof Var t) {
      Expr value = a.value();
      if (value instanceof Cast c) {
        value = c.operand();
      }
      if (value instanceof Binary b && b.left().equals(t) && isArithmetic(b.op())) {
        return t.variable();
      }
    }
    return null;
  }

  private static boolean isArithmetic(final BinaryOp op) {
    return switch (op) {
      case ADD, SUB, MUL, DIV, REM, SHL, SHR, USHR, AND, OR, XOR -> true;
      default -> false;
    };
  }

  private static boolean containsContinue(final List<Stmt> body) {
    final boolean[] found = {false};
    Stmts.forEachStatement(
        body,
        s -> {
          if (s instanceof Stmt.Continue) {
            found[0] = true;
          }
        });
    return found[0];
  }
}
