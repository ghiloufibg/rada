package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.ArrayLiteral;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.NewArray;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code new int[] {1, 2, 3}} compiles to an allocation followed by one store per element; this
 * puts the elements back into an array initializer.
 */
public final class ArrayLiteralRecovery {
  private ArrayLiteralRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, block -> recover(block, body));
  }

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i < result.size(); i++) {
      final Variable array = arrayVariable(result.get(i));
      if (array == null) {
        continue;
      }
      final NewArray creation = (NewArray) valueOf(result.get(i));
      final int length = (Integer) ((Literal) creation.dimensions().get(0)).value();
      final Expr[] elements = new Expr[length];
      int stores = 0;
      int last = -1;
      for (int j = i + 1; j < result.size(); j++) {
        if (!(result.get(j) instanceof Stmt.Assign a)
            || !(a.target() instanceof ArrayGet get)
            || !get.array().equals(new Var(array))
            || !(get.index() instanceof Literal index)
            || !(index.value() instanceof Integer position)
            || position <= last
            || position >= length
            || Exprs.mentions(a.value(), array)) {
          break;
        }
        elements[position] = a.value();
        last = position;
        stores++;
      }
      if (stores == 0 || mentions(whole, array) != stores + 2) {
        continue;
      }
      final ClassDesc component = creation.type().componentType();
      final List<Expr> filled = new ArrayList<>(length);
      for (final Expr e : elements) {
        filled.add(e != null ? e : defaultValue(component));
      }
      final Expr literal = new ArrayLiteral(creation.type(), filled);
      result.set(i, withValue(result.get(i), literal));
      for (int k = 0; k < stores; k++) {
        result.remove(i + 1);
      }
    }
    return result;
  }

  private static Variable arrayVariable(final Stmt s) {
    final Expr value = valueOf(s);
    if (!(value instanceof NewArray creation)
        || creation.dimensions().size() != 1
        || !(creation.dimensions().get(0) instanceof Literal l)
        || !(l.value() instanceof Integer n)
        || n <= 0) {
      return null;
    }
    if (s instanceof Stmt.Declare d) {
      return d.variable();
    }
    return ((Stmt.Assign) s).target() instanceof Var v ? v.variable() : null;
  }

  private static Expr valueOf(final Stmt s) {
    return switch (s) {
      case Stmt.Declare d -> d.init();
      case Stmt.Assign a when a.target() instanceof Var -> a.value();
      default -> null;
    };
  }

  private static Stmt withValue(final Stmt s, final Expr value) {
    return s instanceof Stmt.Declare d
        ? new Stmt.Declare(d.variable(), value)
        : new Stmt.Assign(((Stmt.Assign) s).target(), value);
  }

  private static Expr defaultValue(final ClassDesc component) {
    if (component.equals(Types.BOOLEAN)) {
      return new Literal(false, Types.BOOLEAN);
    }
    if (component.equals(Types.CHAR)) {
      return new Literal((char) 0, Types.CHAR);
    }
    if (component.equals(Types.LONG)) {
      return new Literal(0L, Types.LONG);
    }
    if (component.equals(Types.FLOAT)) {
      return new Literal(0f, Types.FLOAT);
    }
    if (component.equals(Types.DOUBLE)) {
      return new Literal(0d, Types.DOUBLE);
    }
    if (component.isPrimitive()) {
      return new Literal(0, component);
    }
    return new Literal(null, Types.NULL_TYPE);
  }

  private static int mentions(final List<Stmt> whole, final Variable v) {
    final int[] count = {0};
    Stmts.forEachStatement(
        whole,
        s -> {
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var u && u.variable().equals(v)) {
                    count[0]++;
                  }
                  return x;
                });
          }
          if (s instanceof Stmt.Declare d && d.variable().equals(v)) {
            count[0]++;
          }
        });
    return count[0];
  }
}
