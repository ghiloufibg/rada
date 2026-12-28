package dev.rada.printer;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.util.List;
import java.util.stream.Collectors;

final class StmtPrinter {
  private static final String INDENT = "    ";

  private final ExprPrinter expr;
  private final TypeNamer names;
  private final StringBuilder out;

  StmtPrinter(final ExprPrinter expr, final TypeNamer names, final StringBuilder out) {
    this.expr = expr;
    this.names = names;
    this.out = out;
  }

  void block(final List<Stmt> statements, final int depth) {
    for (final Stmt s : statements) {
      statement(s, depth);
    }
  }

  private void line(final int depth, final String text) {
    out.append(INDENT.repeat(depth))
        .append(text.replace("\n", "\n" + INDENT.repeat(depth)))
        .append('\n');
  }

  void statement(final Stmt s, final int depth) {
    switch (s) {
      case Stmt.Assign a -> line(depth, simple(a) + ";");
      case Stmt.Declare d -> line(depth, declaration(d) + ";");
      case Stmt.ExprStmt e -> line(depth, expr.print(e.expr()) + ";");
      case Stmt.Return r ->
          line(depth, r.value() == null ? "return;" : "return " + expr.print(r.value()) + ";");
      case Stmt.Throw t -> line(depth, "throw " + expr.print(t.value()) + ";");
      case Stmt.Guard g ->
          throw new dev.rada.core.RadaPrintException("Pattern guard was not recovered");
      case Stmt.Assert a ->
          line(
              depth,
              "assert "
                  + expr.print(a.condition())
                  + (a.message() == null ? "" : " : " + expr.print(a.message()))
                  + ";");
      case Stmt.MonitorEnter m -> line(depth, "// monitorenter " + expr.print(m.lock()));
      case Stmt.MonitorExit m -> line(depth, "// monitorexit " + expr.print(m.lock()));
      case Stmt.Comment c -> line(depth, "// " + c.text());
      case Stmt.If i -> ifStatement(i, depth, "");
      case Stmt.While w -> {
        line(depth, "while (" + expr.print(w.condition()) + ") {");
        block(w.body(), depth + 1);
        line(depth, "}");
      }
      case Stmt.DoWhile d -> {
        line(depth, "do {");
        block(d.body(), depth + 1);
        line(depth, "} while (" + expr.print(d.condition()) + ");");
      }
      case Stmt.For f -> {
        final String init = forInit(f.init());
        final String update =
            f.update().stream().map(this::inline).collect(Collectors.joining(", "));
        final String condition = f.condition() == null ? "" : expr.print(f.condition());
        line(depth, "for (" + init + "; " + condition + "; " + update + ") {");
        block(f.body(), depth + 1);
        line(depth, "}");
      }
      case Stmt.ForEach f -> {
        line(
            depth,
            "for ("
                + expr.typeOf(f.variable())
                + " "
                + f.variable().name()
                + " : "
                + expr.print(f.iterable())
                + ") {");
        block(f.body(), depth + 1);
        line(depth, "}");
      }
      case Stmt.Labeled l -> {
        if (l.body().size() == 1 && isLoop(l.body().get(0))) {
          line(depth, l.label() + ":");
          statement(l.body().get(0), depth);
        } else {
          line(depth, l.label() + ": {");
          block(l.body(), depth + 1);
          line(depth, "}");
        }
      }
      case Stmt.Break b -> line(depth, b.label() == null ? "break;" : "break " + b.label() + ";");
      case Stmt.Continue c ->
          line(depth, c.label() == null ? "continue;" : "continue " + c.label() + ";");
      case Stmt.Switch sw -> switchStatement(sw, depth);
      case Stmt.Try t -> tryStatement(t, depth);
      case Stmt.Synchronized sy -> {
        line(depth, "synchronized (" + expr.print(sy.lock()) + ") {");
        block(sy.body(), depth + 1);
        line(depth, "}");
      }
    }
  }

  private void ifStatement(final Stmt.If i, final int depth, final String prefix) {
    line(depth, prefix + "if (" + expr.print(i.condition()) + ") {");
    block(i.thenBranch(), depth + 1);
    final List<Stmt> otherwise = i.elseBranch();
    if (otherwise.isEmpty()) {
      line(depth, "}");
    } else if (otherwise.size() == 1 && otherwise.get(0) instanceof Stmt.If chained) {
      out.append(INDENT.repeat(depth)).append("} else ");
      final int mark = out.length();
      ifStatement(chained, depth, "");
      trimLeadingIndent(mark, depth);
    } else {
      line(depth, "} else {");
      block(otherwise, depth + 1);
      line(depth, "}");
    }
  }

  private void trimLeadingIndent(final int from, final int depth) {
    final String indent = INDENT.repeat(depth);
    if (out.indexOf(indent, from) == from) {
      out.delete(from, from + indent.length());
    }
  }

  private void switchStatement(final Stmt.Switch sw, final int depth) {
    line(depth, "switch (" + expr.print(sw.selector()) + ") {");
    for (final Stmt.SwitchCase c : sw.cases()) {
      for (final Expr label : c.labels()) {
        line(depth + 1, "case " + caseLabel(label) + ":");
      }
      if (c.isDefault()) {
        line(depth + 1, "default:");
      }
      block(c.body(), depth + 2);
    }
    line(depth, "}");
  }

  private String caseLabel(final Expr label) {
    if (label instanceof FieldGet f && f.target() == null && f.type().equals(f.owner())) {
      return f.name();
    }
    return expr.print(label);
  }

  private void tryStatement(final Stmt.Try t, final int depth) {
    final String resources =
        t.resources().isEmpty()
            ? ""
            : " ("
                + t.resources().stream().map(this::inline).collect(Collectors.joining("; "))
                + ")";
    line(depth, "try" + resources + " {");
    block(t.body(), depth + 1);
    for (final Stmt.CatchClause c : t.catches()) {
      final String types = c.types().stream().map(names::name).collect(Collectors.joining(" | "));
      line(depth, "} catch (" + types + " " + c.variable().name() + ") {");
      block(c.body(), depth + 1);
    }
    if (t.finallyBlock() != null) {
      line(depth, "} finally {");
      block(t.finallyBlock(), depth + 1);
    }
    line(depth, "}");
  }

  private static boolean isLoop(final Stmt s) {
    return s instanceof Stmt.While
        || s instanceof Stmt.DoWhile
        || s instanceof Stmt.For
        || s instanceof Stmt.ForEach;
  }

  /** Several declarations of one type share a declaration: {@code int i = 0, j = 10}. */
  private String forInit(final List<Stmt> init) {
    final boolean allDeclarations =
        !init.isEmpty() && init.stream().allMatch(s -> s instanceof Stmt.Declare);
    if (allDeclarations && init.size() > 1) {
      final Variable first = ((Stmt.Declare) init.get(0)).variable();
      final boolean sameType =
          init.stream().allMatch(s -> ((Stmt.Declare) s).variable().type().equals(first.type()));
      if (sameType) {
        return expr.typeOf(first)
            + " "
            + init.stream()
                .map(
                    s -> {
                      final Stmt.Declare d = (Stmt.Declare) s;
                      return d.init() == null
                          ? d.variable().name()
                          : d.variable().name() + " = " + expr.print(d.init());
                    })
                .collect(Collectors.joining(", "));
      }
    }
    return init.stream().map(this::inline).collect(Collectors.joining(", "));
  }

  private String inline(final Stmt s) {
    return switch (s) {
      case Stmt.Assign a -> simple(a);
      case Stmt.Declare d -> declaration(d);
      case Stmt.ExprStmt e -> expr.print(e.expr());
      default -> throw new IllegalArgumentException("not an inline statement: " + s);
    };
  }

  private String declaration(final Stmt.Declare d) {
    final Variable v = d.variable();
    final String head = expr.typeOf(v) + " " + v.name();
    return d.init() == null ? head : head + " = " + expr.print(d.init());
  }

  private String simple(final Stmt.Assign a) {
    final Expr target = a.target();
    final Expr value = a.value();
    final String sugared = compound(target, value);
    return sugared != null ? sugared : expr.print(target) + " = " + expr.print(value);
  }

  /** Recognises {@code x = x op y} (optionally narrowed by a cast) and prints {@code x op= y}. */
  private String compound(final Expr target, final Expr value) {
    if (!isStableTarget(target)) {
      return null;
    }
    Expr inner = value;
    boolean narrowed = false;
    if (inner instanceof Cast c && c.type().equals(target.type()) && target.type().isPrimitive()) {
      inner = c.operand();
      narrowed = true;
    }
    if (!(inner instanceof Binary binary) || !binary.left().equals(target)) {
      return null;
    }
    if (!isCompoundOperator(binary.op()) || (!narrowed && !binary.type().equals(target.type()))) {
      return null;
    }
    final String t = expr.print(target);
    final boolean numeric = Types.isNumeric(target.type());
    if (numeric
        && isOne(binary.right())
        && (binary.op() == BinaryOp.ADD || binary.op() == BinaryOp.SUB)) {
      return t + (binary.op() == BinaryOp.ADD ? "++" : "--");
    }
    return t + " " + binary.op().symbol + "= " + expr.print(binary.right());
  }

  private static boolean isCompoundOperator(final BinaryOp op) {
    return switch (op) {
      case ADD, SUB, MUL, DIV, REM, SHL, SHR, USHR, AND, OR, XOR -> true;
      default -> false;
    };
  }

  private static boolean isOne(final Expr e) {
    return e instanceof Literal l
        && (l.value() instanceof Integer i && i == 1
            || l.value() instanceof Long x && x == 1L
            || l.value() instanceof Float f && f == 1f
            || l.value() instanceof Double d && d == 1d);
  }

  /**
   * Targets whose sub-expressions have no side effects, so evaluating them once or twice is equal.
   */
  private static boolean isStableTarget(final Expr target) {
    return switch (target) {
      case Var v -> true;
      case FieldGet f -> f.target() == null || Exprs.isTrivial(f.target());
      case ArrayGet a -> Exprs.isTrivial(a.array()) && Exprs.isTrivial(a.index());
      default -> false;
    };
  }
}
