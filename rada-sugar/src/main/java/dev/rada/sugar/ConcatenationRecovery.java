package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.util.ArrayList;
import java.util.List;

/**
 * Before JDK 9 javac compiled string concatenation into a StringBuilder chain; this turns such a
 * chain back into a {@code +} expression.
 */
public final class ConcatenationRecovery {
  private static final String BUILDER = "Ljava/lang/StringBuilder;";

  private ConcatenationRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        Stmts.mapExpressions(
                            s, e -> Exprs.transform(e, ConcatenationRecovery::recover)))
                .toList());
  }

  private static Expr recover(final Expr e) {
    if (!(e instanceof Call toString)
        || toString.kind() != CallKind.VIRTUAL
        || !toString.name().equals("toString")
        || !toString.owner().descriptorString().equals(BUILDER)) {
      return e;
    }
    final List<Expr> operands = new ArrayList<>();
    Expr current = toString.target();
    while (current instanceof Call append
        && append.name().equals("append")
        && append.owner().descriptorString().equals(BUILDER)
        && append.args().size() == 1
        && isConcatenable(append.args().get(0))) {
      operands.add(0, append.args().get(0));
      current = append.target();
    }
    if (!(current instanceof New created) || !created.type().descriptorString().equals(BUILDER)) {
      return e;
    }
    if (created.args().size() == 1
        && created.constructor().parameterType(0).equals(dev.rada.ir.Types.STRING)) {
      operands.add(0, created.args().get(0));
    } else if (!created.args().isEmpty()) {
      return e;
    }
    return operands.isEmpty() ? e : Exprs.concatenate(operands);
  }

  /** append(char[]) adds the characters, while + would print the array object. */
  private static boolean isConcatenable(final Expr argument) {
    return !argument.type().isArray();
  }
}
