package dev.rada.cli;

import dev.rada.ir.Expr;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.lang.constant.ClassDesc;
import java.util.List;

/**
 * Inside the body of an enum constant, javac names the constant's own class as the owner of static
 * members it inherits ({@code State$1.OPEN}). That class has no name in source, so such references
 * are written against the enum itself.
 */
final class OwnerNormalization {
  private OwnerNormalization() {}

  static List<Stmt> apply(final List<Stmt> body, final ClassDesc from, final ClassDesc to) {
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        Stmts.mapExpressions(
                            s, e -> Exprs.transform(e, x -> redirect(x, from, to))))
                .toList());
  }

  private static Expr redirect(final Expr e, final ClassDesc from, final ClassDesc to) {
    if (e instanceof Expr.FieldGet f && f.target() == null && f.owner().equals(from)) {
      return new Expr.FieldGet(null, to, f.name(), f.type());
    }
    if (e instanceof Expr.Call c && c.kind() == Expr.CallKind.STATIC && c.owner().equals(from)) {
      return new Expr.Call(c.kind(), null, to, c.name(), c.descriptor(), c.args());
    }
    return e;
  }
}
