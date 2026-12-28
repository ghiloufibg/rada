package dev.rada.structure;

import dev.rada.ir.Cfg;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Last resort for graphs that cannot be structured, such as irreducible loops: every block becomes
 * a case of a switch inside a loop, and jumps assign the next state. It is valid Java for any
 * control flow, but not pretty.
 */
final class StateMachine {
  private static final String DISPATCH = "dispatch";

  private StateMachine() {}

  static List<Stmt> build(final FlowGraph graph, final MethodBody body) {
    final Variable state = new Variable("state", Types.INT, false);
    final Variable selector = new Variable("selected", Types.INT, false);
    final Var stateRef = new Var(state);
    final Set<Variable> variables = new LinkedHashSet<>();
    graph
        .nodes()
        .values()
        .forEach(
            n -> {
              n.statements().forEach(s -> collect(s, variables));
              if (n.terminator() instanceof Cfg.Terminator.Branch b) {
                collect(new Stmt.ExprStmt(b.condition()), variables);
              } else if (n.terminator() instanceof Cfg.Terminator.Switch sw) {
                collect(new Stmt.ExprStmt(sw.selector()), variables);
              }
            });
    variables.removeAll(body.parameters());
    if (body.thisVariable() != null) {
      variables.remove(body.thisVariable());
    }

    final List<Stmt> result = new ArrayList<>();
    for (final Variable v : variables) {
      result.add(new Stmt.Declare(v, defaultValue(v.type())));
    }
    result.add(new Stmt.Declare(state, Exprs.intLiteral(graph.entry())));

    final List<Stmt.SwitchCase> cases = new ArrayList<>();
    for (final var entry : graph.nodes().entrySet()) {
      final List<Stmt> code = new ArrayList<>(entry.getValue().statements());
      switch (entry.getValue().terminator()) {
        case Cfg.Terminator.End e -> {}
        case Cfg.Terminator.Goto g -> code.addAll(jump(stateRef, g.target()));
        case Cfg.Terminator.Branch b ->
            code.add(
                new Stmt.If(
                    b.condition(), jump(stateRef, b.whenTrue()), jump(stateRef, b.whenFalse())));
        case Cfg.Terminator.Switch sw -> {
          code.add(new Stmt.Assign(new Var(selector), sw.selector()));
          for (int i = 0; i < sw.keys().size(); i++) {
            final Expr test =
                new Expr.Binary(
                    BinaryOp.EQ,
                    new Var(selector),
                    Exprs.intLiteral(sw.keys().get(i)),
                    Types.BOOLEAN);
            code.add(new Stmt.If(test, jump(stateRef, sw.targets().get(i)), List.of()));
          }
          code.addAll(jump(stateRef, sw.defaultTarget()));
        }
      }
      cases.add(new Stmt.SwitchCase(List.of(Exprs.intLiteral(entry.getKey())), false, code));
    }
    final boolean usesSelector =
        graph.nodes().values().stream()
            .anyMatch(n -> n.terminator() instanceof Cfg.Terminator.Switch);
    if (usesSelector) {
      result.add(1, new Stmt.Declare(selector, Exprs.intLiteral(0)));
    }
    final Stmt dispatch = new Stmt.Switch(stateRef, cases);
    result.add(
        new Stmt.Labeled(
            DISPATCH,
            List.of(new Stmt.While(new Literal(true, Types.BOOLEAN), List.of(dispatch)))));
    return result;
  }

  private static List<Stmt> jump(final Var state, final int target) {
    return List.of(new Stmt.Assign(state, Exprs.intLiteral(target)), new Stmt.Continue(DISPATCH));
  }

  private static Expr defaultValue(final ClassDesc type) {
    if (type.equals(Types.BOOLEAN)) {
      return new Literal(false, Types.BOOLEAN);
    }
    if (type.equals(Types.LONG)) {
      return new Literal(0L, Types.LONG);
    }
    if (type.equals(Types.FLOAT)) {
      return new Literal(0f, Types.FLOAT);
    }
    if (type.equals(Types.DOUBLE)) {
      return new Literal(0d, Types.DOUBLE);
    }
    if (type.equals(Types.CHAR)) {
      return new Literal((char) 0, Types.CHAR);
    }
    if (type.isPrimitive()) {
      return new Literal(0, type);
    }
    return new Literal(null, Types.NULL_TYPE);
  }

  private static void collect(final Stmt s, final Set<Variable> into) {
    Stmts.forEachStatement(
        List.of(s),
        inner -> {
          for (final Expr e : Stmts.expressions(inner)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var v) {
                    into.add(v.variable());
                  }
                  return x;
                });
          }
        });
  }
}
