package dev.rada.structure;

import dev.rada.ir.Stmt;
import java.util.List;

/** Answers whether control can ever fall out of the end of a statement list. */
final class Divergence {
  private Divergence() {}

  static boolean always(final List<Stmt> statements) {
    if (statements.isEmpty()) {
      return false;
    }
    return switch (statements.get(statements.size() - 1)) {
      case Stmt.Return r -> true;
      case Stmt.Throw t -> true;
      case Stmt.Break b -> true;
      case Stmt.Continue c -> true;
      case Stmt.If i ->
          !i.elseBranch().isEmpty() && always(i.thenBranch()) && always(i.elseBranch());
      default -> false;
    };
  }
}
