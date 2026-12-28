package dev.rada.sugar;

import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.util.ArrayList;
import java.util.List;

/** Removes jumps that the structurer emitted but that Java does not need. */
public final class ControlFlowCleanup {
  private ControlFlowCleanup() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, ControlFlowCleanup::cleanBlock);
  }

  private static List<Stmt> cleanBlock(final List<Stmt> block) {
    final List<Stmt> result = new ArrayList<>(block.size());
    for (final Stmt s : block) {
      result.add(clean(s));
    }
    return result;
  }

  private static Stmt clean(final Stmt s) {
    return switch (s) {
      case Stmt.While w -> new Stmt.While(w.condition(), stripTail(w.body(), null));
      case Stmt.DoWhile d -> new Stmt.DoWhile(stripTail(d.body(), null), d.condition());
      case Stmt.For f ->
          new Stmt.For(f.init(), f.condition(), f.update(), stripTail(f.body(), null));
      case Stmt.Labeled l -> cleanLabeled(l);
      case Stmt.If i when i.thenBranch().isEmpty() && !i.elseBranch().isEmpty() ->
          new Stmt.If(Exprs.negate(i.condition()), i.elseBranch(), List.of());
      default -> s;
    };
  }

  private static Stmt cleanLabeled(final Stmt.Labeled l) {
    if (l.body().size() != 1) {
      return l;
    }
    final Stmt inner =
        switch (l.body().get(0)) {
          case Stmt.While w -> new Stmt.While(w.condition(), stripTail(w.body(), l.label()));
          case Stmt.DoWhile d -> new Stmt.DoWhile(stripTail(d.body(), l.label()), d.condition());
          case Stmt.For f ->
              new Stmt.For(f.init(), f.condition(), f.update(), stripTail(f.body(), l.label()));
          default -> l.body().get(0);
        };
    return usesLabel(inner, l.label()) ? new Stmt.Labeled(l.label(), List.of(inner)) : inner;
  }

  /** A continue as the last thing a loop body does is the same as falling off the end. */
  private static List<Stmt> stripTail(final List<Stmt> body, final String ownLabel) {
    if (body.isEmpty()) {
      return body;
    }
    final Stmt last = body.get(body.size() - 1);
    final List<Stmt> head = body.subList(0, body.size() - 1);
    if (last instanceof Stmt.Continue c && (c.label() == null || c.label().equals(ownLabel))) {
      return head;
    }
    if (last instanceof Stmt.If i) {
      final List<Stmt> rebuilt = new ArrayList<>(head);
      rebuilt.add(
          new Stmt.If(
              i.condition(),
              stripTail(i.thenBranch(), ownLabel),
              stripTail(i.elseBranch(), ownLabel)));
      return rebuilt;
    }
    return body;
  }

  private static boolean usesLabel(final Stmt s, final String label) {
    final boolean[] used = {false};
    Stmts.forEachStatement(
        List.of(s),
        x -> {
          if (x instanceof Stmt.Break b && label.equals(b.label())
              || x instanceof Stmt.Continue c && label.equals(c.label())) {
            used[0] = true;
          }
        });
    return used[0];
  }
}
