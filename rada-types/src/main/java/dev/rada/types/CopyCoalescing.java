package dev.rada.types;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Operand-stack values that pass through several blocks are copied from one compiler variable to
 * the next. When a variable is only ever assigned copies of one other variable, they are the same
 * value, so the copies are dropped and the original is used directly.
 */
public final class CopyCoalescing {
  private CopyCoalescing() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    final Map<Variable, Set<Expr>> assigned = new HashMap<>();
    Stmts.forEachStatement(
        body,
        s -> {
          if (s instanceof Stmt.Assign a && a.target() instanceof Var t && isStack(t.variable())) {
            assigned.computeIfAbsent(t.variable(), k -> new HashSet<>()).add(a.value());
          }
        });
    final Map<Variable, Variable> alias = new HashMap<>();
    assigned.forEach(
        (variable, values) -> {
          if (values.size() == 1
              && values.iterator().next() instanceof Var source
              && isStack(source.variable())
              && !source.variable().equals(variable)) {
            alias.put(variable, source.variable());
          }
        });
    if (alias.isEmpty()) {
      return body;
    }
    alias.replaceAll((k, v) -> resolve(v, alias));
    final List<Stmt> pruned =
        Stmts.mapAllBlocks(
            body,
            block ->
                block.stream()
                    .filter(
                        s ->
                            !(s instanceof Stmt.Assign a
                                && a.target() instanceof Var t
                                && alias.containsKey(t.variable())))
                    .toList());
    return Stmts.mapAllBlocks(
        pruned,
        block ->
            block.stream()
                .map(s -> Stmts.mapExpressions(s, e -> Exprs.transform(e, x -> rename(x, alias))))
                .toList());
  }

  private static Expr rename(final Expr e, final Map<Variable, Variable> alias) {
    if (e instanceof Var v && alias.containsKey(v.variable())) {
      return new Var(alias.get(v.variable()));
    }
    return e;
  }

  private static Variable resolve(final Variable v, final Map<Variable, Variable> alias) {
    Variable current = v;
    final Set<Variable> seen = new HashSet<>();
    while (alias.containsKey(current) && seen.add(current)) {
      current = alias.get(current);
    }
    return current;
  }

  private static boolean isStack(final Variable v) {
    return v.name().startsWith("stack");
  }
}
