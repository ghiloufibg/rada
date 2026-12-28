package dev.rada.sugar;

import dev.rada.ir.StatementCopies;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.util.List;

/**
 * javac inlines the finally block in front of every exit of the protected region. Once the
 * structurer has produced the try statement with its finally block, those copies are removed.
 */
public final class FinallyCopyRemoval {
  private FinallyCopyRemoval() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(
        body, block -> block.stream().map(FinallyCopyRemoval::remove).toList());
  }

  private static Stmt remove(final Stmt s) {
    if (!(s instanceof Stmt.Try t) || t.finallyBlock() == null || t.finallyBlock().isEmpty()) {
      return s;
    }
    final List<Stmt> copy = t.finallyBlock();
    return new Stmt.Try(
        t.resources(),
        StatementCopies.strip(t.body(), copy),
        t.catches().stream()
            .map(
                c ->
                    new Stmt.CatchClause(
                        c.types(), c.variable(), StatementCopies.strip(c.body(), copy)))
            .toList(),
        copy);
  }
}
