package dev.rada.ir;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Generic traversal and rebuilding of statements. */
public final class Stmts {
  private Stmts() {}

  /** Expressions evaluated by the statement itself, excluding nested statements, in order. */
  public static List<Expr> expressions(final Stmt s) {
    return switch (s) {
      case Stmt.Assign a -> List.of(a.target(), a.value());
      case Stmt.Declare d -> d.init() == null ? List.of() : List.of(d.init());
      case Stmt.ExprStmt e -> List.of(e.expr());
      case Stmt.Return r -> r.value() == null ? List.of() : List.of(r.value());
      case Stmt.Throw t -> List.of(t.value());
      case Stmt.Guard g -> List.of(g.condition());
      case Stmt.Assert a ->
          a.message() == null ? List.of(a.condition()) : List.of(a.condition(), a.message());
      case Stmt.MonitorEnter m -> List.of(m.lock());
      case Stmt.MonitorExit m -> List.of(m.lock());
      case Stmt.Comment c -> List.of();
      case Stmt.If i -> List.of(i.condition());
      case Stmt.While w -> List.of(w.condition());
      case Stmt.DoWhile d -> List.of(d.condition());
      case Stmt.For f -> f.condition() == null ? List.of() : List.of(f.condition());
      case Stmt.ForEach f -> List.of(f.iterable());
      case Stmt.Labeled l -> List.of();
      case Stmt.Break b -> List.of();
      case Stmt.Continue c -> List.of();
      case Stmt.Switch sw -> List.of(sw.selector());
      case Stmt.Try t -> List.of();
      case Stmt.Synchronized sy -> List.of(sy.lock());
    };
  }

  /** Nested statement lists, in source order. */
  public static List<List<Stmt>> blocks(final Stmt s) {
    return switch (s) {
      case Stmt.If i -> List.of(i.thenBranch(), i.elseBranch());
      case Stmt.While w -> List.of(w.body());
      case Stmt.DoWhile d -> List.of(d.body());
      case Stmt.For f -> List.of(f.init(), f.update(), f.body());
      case Stmt.ForEach f -> List.of(f.body());
      case Stmt.Labeled l -> List.of(l.body());
      case Stmt.Switch sw -> sw.cases().stream().map(Stmt.SwitchCase::body).toList();
      case Stmt.Try t -> {
        final List<List<Stmt>> all = new ArrayList<>();
        all.add(t.resources());
        all.add(t.body());
        t.catches().forEach(c -> all.add(c.body()));
        if (t.finallyBlock() != null) {
          all.add(t.finallyBlock());
        }
        yield all;
      }
      case Stmt.Synchronized sy -> List.of(sy.body());
      default -> List.of();
    };
  }

  /** Rebuilds the statement with every nested statement list replaced by f(list). */
  public static Stmt mapBlocks(final Stmt s, final UnaryOperator<List<Stmt>> f) {
    return switch (s) {
      case Stmt.If i ->
          new Stmt.If(i.condition(), f.apply(i.thenBranch()), f.apply(i.elseBranch()));
      case Stmt.While w -> new Stmt.While(w.condition(), f.apply(w.body()));
      case Stmt.DoWhile d -> new Stmt.DoWhile(f.apply(d.body()), d.condition());
      case Stmt.For x ->
          new Stmt.For(f.apply(x.init()), x.condition(), f.apply(x.update()), f.apply(x.body()));
      case Stmt.ForEach x -> new Stmt.ForEach(x.variable(), x.iterable(), f.apply(x.body()));
      case Stmt.Labeled l -> new Stmt.Labeled(l.label(), f.apply(l.body()));
      case Stmt.Switch sw ->
          new Stmt.Switch(
              sw.selector(),
              sw.cases().stream()
                  .map(c -> new Stmt.SwitchCase(c.labels(), c.isDefault(), f.apply(c.body())))
                  .toList());
      case Stmt.Try t ->
          new Stmt.Try(
              f.apply(t.resources()),
              f.apply(t.body()),
              t.catches().stream()
                  .map(c -> new Stmt.CatchClause(c.types(), c.variable(), f.apply(c.body())))
                  .toList(),
              t.finallyBlock() == null ? null : f.apply(t.finallyBlock()));
      case Stmt.Synchronized sy -> new Stmt.Synchronized(sy.lock(), f.apply(sy.body()));
      default -> s;
    };
  }

  /** Rebuilds the statement with every directly held expression replaced by f(expr). */
  public static Stmt mapExpressions(final Stmt s, final UnaryOperator<Expr> f) {
    return switch (s) {
      case Stmt.Assign a -> new Stmt.Assign(f.apply(a.target()), f.apply(a.value()));
      case Stmt.Declare d ->
          new Stmt.Declare(d.variable(), d.init() == null ? null : f.apply(d.init()));
      case Stmt.ExprStmt e -> new Stmt.ExprStmt(f.apply(e.expr()));
      case Stmt.Return r -> new Stmt.Return(r.value() == null ? null : f.apply(r.value()));
      case Stmt.Throw t -> new Stmt.Throw(f.apply(t.value()));
      case Stmt.Guard g -> new Stmt.Guard(f.apply(g.condition()));
      case Stmt.Assert a ->
          new Stmt.Assert(
              f.apply(a.condition()), a.message() == null ? null : f.apply(a.message()));
      case Stmt.MonitorEnter m -> new Stmt.MonitorEnter(f.apply(m.lock()));
      case Stmt.MonitorExit m -> new Stmt.MonitorExit(f.apply(m.lock()));
      case Stmt.If i -> new Stmt.If(f.apply(i.condition()), i.thenBranch(), i.elseBranch());
      case Stmt.While w -> new Stmt.While(f.apply(w.condition()), w.body());
      case Stmt.DoWhile d -> new Stmt.DoWhile(d.body(), f.apply(d.condition()));
      case Stmt.For x ->
          new Stmt.For(
              x.init(),
              x.condition() == null ? null : f.apply(x.condition()),
              x.update(),
              x.body());
      case Stmt.ForEach x -> new Stmt.ForEach(x.variable(), f.apply(x.iterable()), x.body());
      case Stmt.Switch sw -> new Stmt.Switch(f.apply(sw.selector()), sw.cases());
      case Stmt.Synchronized sy -> new Stmt.Synchronized(f.apply(sy.lock()), sy.body());
      default -> s;
    };
  }

  /** Applies a block transformation to the statement lists nested at any depth, innermost first. */
  public static List<Stmt> mapAllBlocks(final List<Stmt> block, final UnaryOperator<List<Stmt>> f) {
    final List<Stmt> rebuilt = new ArrayList<>(block.size());
    for (final Stmt s : block) {
      rebuilt.add(mapBlocks(s, inner -> mapAllBlocks(inner, f)));
    }
    return f.apply(rebuilt);
  }

  public static void forEachStatement(final List<Stmt> block, final Consumer<Stmt> action) {
    for (final Stmt s : block) {
      action.accept(s);
      for (final List<Stmt> inner : blocks(s)) {
        forEachStatement(inner, action);
      }
    }
  }

  public static boolean mentions(final Stmt s, final Variable v) {
    for (final Expr e : expressions(s)) {
      if (Exprs.mentions(e, v)) {
        return true;
      }
    }
    if (s instanceof Stmt.Declare d && d.variable().equals(v)) {
      return true;
    }
    if (s instanceof Stmt.ForEach f && f.variable().equals(v)) {
      return true;
    }
    if (s instanceof Stmt.Try t) {
      for (final Stmt.CatchClause c : t.catches()) {
        if (c.variable().equals(v)) {
          return true;
        }
      }
    }
    for (final List<Stmt> inner : blocks(s)) {
      for (final Stmt child : inner) {
        if (mentions(child, v)) {
          return true;
        }
      }
    }
    return false;
  }

  public static boolean mentions(final List<Stmt> block, final Variable v) {
    return block.stream().anyMatch(s -> mentions(s, v));
  }
}
