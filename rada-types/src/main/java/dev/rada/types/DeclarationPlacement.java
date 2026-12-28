package dev.rada.types;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Turns first assignments into declarations. A variable is declared in the narrowest block that
 * contains every use, at its first assignment when that is a plain statement of that block.
 */
public final class DeclarationPlacement {
  private DeclarationPlacement() {}

  public static List<Stmt> apply(
      final List<Stmt> body, final Collection<Variable> alreadyDeclared) {
    final Set<Variable> introduced = new HashSet<>(alreadyDeclared);
    Stmts.forEachStatement(
        body,
        s -> {
          switch (s) {
            case Stmt.Declare d -> introduced.add(d.variable());
            case Stmt.ForEach f -> introduced.add(f.variable());
            case Stmt.Try t -> t.catches().forEach(c -> introduced.add(c.variable()));
            case Stmt.Switch sw ->
                sw.cases()
                    .forEach(
                        c ->
                            c.labels()
                                .forEach(
                                    l -> {
                                      if (l instanceof Expr.TypePattern p) {
                                        introduced.add(p.binding());
                                      }
                                    }));
            default -> {}
          }
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Expr.InstanceOf io && io.binding() != null) {
                    introduced.add(io.binding());
                  }
                  return x;
                });
          }
        });
    return place(body, introduced);
  }

  private static List<Stmt> place(final List<Stmt> block, final Set<Variable> declared) {
    final Set<Variable> candidates = new LinkedHashSet<>();
    for (final Stmt s : block) {
      collect(s, candidates);
    }
    candidates.removeAll(declared);

    final List<Stmt> result = new ArrayList<>(block);
    final Set<Variable> declaredHere = new HashSet<>(declared);
    final List<Stmt> inserts = new ArrayList<>();
    final List<Integer> insertAt = new ArrayList<>();
    for (final Variable v : candidates) {
      final int first = firstMention(block, v);
      if (canPushDown(block.get(first), v, block, first)) {
        continue;
      }
      declaredHere.add(v);
      final Stmt s = result.get(first);
      if (s instanceof Stmt.Assign a
          && a.target() instanceof Var t
          && t.variable().equals(v)
          && !Exprs.mentions(a.value(), v)) {
        result.set(first, new Stmt.Declare(v, a.value()));
      } else {
        inserts.add(new Stmt.Declare(v, null));
        insertAt.add(first);
      }
    }
    for (int i = inserts.size() - 1; i >= 0; i--) {
      result.add(insertAt.get(i), inserts.get(i));
    }
    final List<Stmt> recursed = new ArrayList<>(result.size());
    for (final Stmt s : result) {
      recursed.add(Stmts.mapBlocks(s, inner -> place(inner, declaredHere)));
    }
    return recursed;
  }

  private static boolean canPushDown(
      final Stmt first, final Variable v, final List<Stmt> block, final int firstIndex) {
    for (int i = firstIndex + 1; i < block.size(); i++) {
      if (Stmts.mentions(block.get(i), v)) {
        return false;
      }
    }
    for (final Expr e : Stmts.expressions(first)) {
      if (Exprs.mentions(e, v)) {
        return false;
      }
    }
    if (first instanceof Stmt.ForEach f && f.variable().equals(v)) {
      return false;
    }
    if (first instanceof Stmt.For loop
        && (Stmts.mentions(loop.update(), v) || Stmts.mentions(loop.init(), v))) {
      // a for header cannot hold the declaration of a variable the body or condition also uses
      return false;
    }
    int blocksMentioning = 0;
    for (final List<Stmt> inner : Stmts.blocks(first)) {
      if (Stmts.mentions(inner, v)) {
        blocksMentioning++;
      }
    }
    return blocksMentioning == 1;
  }

  private static int firstMention(final List<Stmt> block, final Variable v) {
    for (int i = 0; i < block.size(); i++) {
      if (Stmts.mentions(block.get(i), v)) {
        return i;
      }
    }
    throw new IllegalStateException("variable not mentioned: " + v);
  }

  private static void collect(final Stmt s, final Set<Variable> into) {
    for (final Expr e : Stmts.expressions(s)) {
      Exprs.transform(
          e,
          x -> {
            if (x instanceof Var v) {
              into.add(v.variable());
            }
            return x;
          });
    }
    for (final List<Stmt> inner : Stmts.blocks(s)) {
      inner.forEach(child -> collect(child, into));
    }
  }
}
