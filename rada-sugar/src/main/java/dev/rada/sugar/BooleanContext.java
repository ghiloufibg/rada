package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

/**
 * The JVM has no boolean type: true and false are the ints 1 and 0, so a comparison used as a value
 * compiles to a branch assigning 1 or 0. Where the context expects a boolean, put the condition
 * back.
 */
public final class BooleanContext {
  private BooleanContext() {}

  public static List<Stmt> apply(final List<Stmt> body, final ClassDesc returnType) {
    return block(body, returnType);
  }

  private static List<Stmt> block(final List<Stmt> statements, final ClassDesc returnType) {
    final List<Stmt> result = new ArrayList<>(statements.size());
    for (final Stmt s : statements) {
      result.add(statement(s, returnType));
    }
    return result;
  }

  private static Stmt statement(final Stmt s, final ClassDesc returnType) {
    final Stmt withExpressions =
        switch (s) {
          case Stmt.Return r ->
              new Stmt.Return(r.value() == null ? null : fix(r.value(), returnType));
          case Stmt.Assign a ->
              new Stmt.Assign(fix(a.target(), null), fix(a.value(), a.target().type()));
          case Stmt.Declare d ->
              new Stmt.Declare(
                  d.variable(), d.init() == null ? null : fix(d.init(), d.variable().type()));
          case Stmt.If i ->
              new Stmt.If(fix(i.condition(), Types.BOOLEAN), i.thenBranch(), i.elseBranch());
          case Stmt.While w -> new Stmt.While(fix(w.condition(), Types.BOOLEAN), w.body());
          case Stmt.DoWhile d -> new Stmt.DoWhile(d.body(), fix(d.condition(), Types.BOOLEAN));
          case Stmt.For f ->
              new Stmt.For(
                  f.init(),
                  f.condition() == null ? null : fix(f.condition(), Types.BOOLEAN),
                  f.update(),
                  f.body());
          default -> Stmts.mapExpressions(s, e -> fix(e, null));
        };
    return Stmts.mapBlocks(withExpressions, inner -> block(inner, returnType));
  }

  /** expected is the type the surrounding context needs, or null when unconstrained. */
  static Expr fix(final Expr e, final ClassDesc expected) {
    final Expr rebuilt = children(e, expected);
    if (Types.BOOLEAN.equals(expected)) {
      return asBoolean(rebuilt);
    }
    return rebuilt;
  }

  private static Expr children(final Expr e, final ClassDesc expected) {
    return switch (e) {
      case Binary b -> binary(b);
      case Unary u when u.op() == UnaryOp.NOT ->
          new Unary(UnaryOp.NOT, fix(u.operand(), Types.BOOLEAN), Types.BOOLEAN);
      case Unary u -> new Unary(u.op(), fix(u.operand(), null), u.type());
      case Conditional c -> conditional(c, expected);
      case Call c -> call(c);
      case New n ->
          new New(n.type(), n.constructor(), arguments(n.args(), n.constructor().parameterList()));
      case ArrayGet a -> new ArrayGet(fix(a.array(), null), fix(a.index(), null), a.type());
      case Expr.Cast c -> new Expr.Cast(c.type(), fix(c.operand(), null));
      case Expr.FieldGet f ->
          f.target() == null
              ? f
              : new Expr.FieldGet(fix(f.target(), null), f.owner(), f.name(), f.type());
      default -> e;
    };
  }

  /** An int-valued conditional is not a constant, so a char result needs its branches as chars. */
  private static Expr conditional(final Conditional c, final ClassDesc expected) {
    Expr whenTrue = fix(c.whenTrue(), expected);
    Expr whenFalse = fix(c.whenFalse(), expected);
    ClassDesc type = c.type();
    final boolean narrow =
        Types.CHAR.equals(expected) || Types.BYTE.equals(expected) || Types.SHORT.equals(expected);
    if (narrow && type.equals(Types.INT)) {
      whenTrue = Exprs.coerce(whenTrue, expected, true);
      whenFalse = Exprs.coerce(whenFalse, expected, true);
      type = expected;
    }
    return new Conditional(fix(c.condition(), Types.BOOLEAN), whenTrue, whenFalse, type);
  }

  private static Expr binary(final Binary b) {
    final BinaryOp op = b.op();
    if (op == BinaryOp.LAND || op == BinaryOp.LOR) {
      return new Binary(op, fix(b.left(), Types.BOOLEAN), fix(b.right(), Types.BOOLEAN), b.type());
    }
    if (op == BinaryOp.EQ || op == BinaryOp.NE) {
      final boolean booleanSide =
          b.left().type().equals(Types.BOOLEAN) || b.right().type().equals(Types.BOOLEAN);
      if (booleanSide) {
        return new Binary(
            op, fix(b.left(), Types.BOOLEAN), fix(b.right(), Types.BOOLEAN), b.type());
      }
    }
    if (b.type().equals(Types.BOOLEAN)
        && (op == BinaryOp.AND || op == BinaryOp.OR || op == BinaryOp.XOR)) {
      return new Binary(op, fix(b.left(), Types.BOOLEAN), fix(b.right(), Types.BOOLEAN), b.type());
    }
    return new Binary(op, fix(b.left(), null), fix(b.right(), null), b.type());
  }

  private static Expr call(final Call c) {
    return new Call(
        c.kind(),
        c.target() == null ? null : fix(c.target(), null),
        c.owner(),
        c.name(),
        c.descriptor(),
        arguments(c.args(), c.descriptor().parameterList()));
  }

  private static List<Expr> arguments(final List<Expr> args, final List<ClassDesc> parameters) {
    final List<Expr> result = new ArrayList<>(args.size());
    for (int i = 0; i < args.size(); i++) {
      result.add(fix(args.get(i), i < parameters.size() ? parameters.get(i) : null));
    }
    return result;
  }

  private static Expr asBoolean(final Expr e) {
    if (e instanceof Literal l && l.value() instanceof Integer i && (i == 0 || i == 1)) {
      return new Literal(i == 1, Types.BOOLEAN);
    }
    if (e instanceof Conditional c) {
      if (isLiteral(c.whenTrue(), true) && isLiteral(c.whenFalse(), false)) {
        return c.condition();
      }
      if (isLiteral(c.whenTrue(), false) && isLiteral(c.whenFalse(), true)) {
        return Exprs.negate(c.condition());
      }
      final Expr a = asBoolean(c.whenTrue());
      final Expr b = asBoolean(c.whenFalse());
      if (a.type().equals(Types.BOOLEAN) && b.type().equals(Types.BOOLEAN)) {
        return new Conditional(c.condition(), a, b, Types.BOOLEAN);
      }
    }
    return e;
  }

  private static boolean isLiteral(final Expr e, final boolean value) {
    if (e instanceof Literal l) {
      return l.value() instanceof Boolean b
          ? b == value
          : l.value() instanceof Integer i && i == (value ? 1 : 0);
    }
    return false;
  }
}
