package dev.rada.ir;

import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.ArrayLength;
import dev.rada.ir.Expr.ArrayLiteral;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Compare;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.GenericCast;
import dev.rada.ir.Expr.InstanceOf;
import dev.rada.ir.Expr.Lambda;
import dev.rada.ir.Expr.LambdaExpr;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.MethodRef;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.NewArray;
import dev.rada.ir.Expr.RecordMethod;
import dev.rada.ir.Expr.SwitchExpr;
import dev.rada.ir.Expr.TypePattern;
import dev.rada.ir.Expr.TypeSwitchIndex;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Expr.Uninit;
import dev.rada.ir.Expr.Var;
import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.function.UnaryOperator;

/** Pure helper functions over expressions. */
public final class Exprs {
  private Exprs() {}

  public static Expr intLiteral(final int value) {
    return new Literal(value, Types.INT);
  }

  /** Literal or variable reference, or arithmetic on those that cannot throw or observe state. */
  public static boolean isTrivial(final Expr e) {
    return switch (e) {
      case Literal l -> true;
      case Var v -> true;
      case Uninit u -> true;
      case Unary u -> isTrivial(u.operand());
      case Binary b ->
          b.op() != BinaryOp.DIV
              && b.op() != BinaryOp.REM
              && isTrivial(b.left())
              && isTrivial(b.right());
      case Cast c -> c.type().isPrimitive() && isTrivial(c.operand());
      default -> false;
    };
  }

  public static boolean mentions(final Expr e, final Variable v) {
    return switch (e) {
      case Var x -> x.variable().equals(v);
      case Literal l -> false;
      case Uninit u -> false;
      case Binary b -> mentions(b.left(), v) || mentions(b.right(), v);
      case Unary u -> mentions(u.operand(), v);
      case Cast c -> mentions(c.operand(), v);
      case FieldGet f -> f.target() != null && mentions(f.target(), v);
      case ArrayGet a -> mentions(a.array(), v) || mentions(a.index(), v);
      case ArrayLength a -> mentions(a.array(), v);
      case Call c ->
          (c.target() != null && mentions(c.target(), v))
              || c.args().stream().anyMatch(a -> mentions(a, v));
      case New n -> n.args().stream().anyMatch(a -> mentions(a, v));
      case NewArray n -> n.dimensions().stream().anyMatch(a -> mentions(a, v));
      case ArrayLiteral n -> n.elements().stream().anyMatch(a -> mentions(a, v));
      case InstanceOf i -> mentions(i.operand(), v) || v.equals(i.binding());
      case Conditional c ->
          mentions(c.condition(), v) || mentions(c.whenTrue(), v) || mentions(c.whenFalse(), v);
      case Compare c -> mentions(c.left(), v) || mentions(c.right(), v);
      case Lambda l -> l.captured().stream().anyMatch(a -> mentions(a, v));
      case LambdaExpr l -> Stmts.mentions(l.body(), v);
      case MethodRef r -> r.receiver() != null && mentions(r.receiver(), v);
      case RecordMethod r -> false;
      case TypeSwitchIndex t -> mentions(t.subject(), v) || mentions(t.restart(), v);
      case TypePattern p -> v.equals(p.binding()) || (p.guard() != null && mentions(p.guard(), v));
      case GenericCast g -> mentions(g.operand(), v);
      case SwitchExpr s ->
          mentions(s.selector(), v)
              || s.arms().stream()
                  .anyMatch(
                      a ->
                          Stmts.mentions(a.body(), v)
                              || (a.value() != null && mentions(a.value(), v)));
    };
  }

  /** Rebuilds the expression bottom-up applying f to every node after its children. */
  public static Expr transform(final Expr e, final UnaryOperator<Expr> f) {
    final Expr rebuilt =
        switch (e) {
          case Literal l -> l;
          case Var v -> v;
          case Uninit u -> u;
          case Binary b ->
              new Binary(b.op(), transform(b.left(), f), transform(b.right(), f), b.type());
          case Unary u -> new Unary(u.op(), transform(u.operand(), f), u.type());
          case Cast c -> new Cast(c.type(), transform(c.operand(), f));
          case FieldGet g ->
              new FieldGet(
                  g.target() == null ? null : transform(g.target(), f),
                  g.owner(),
                  g.name(),
                  g.type());
          case ArrayGet a ->
              new ArrayGet(transform(a.array(), f), transform(a.index(), f), a.type());
          case ArrayLength a -> new ArrayLength(transform(a.array(), f));
          case Call c ->
              new Call(
                  c.kind(),
                  c.target() == null ? null : transform(c.target(), f),
                  c.owner(),
                  c.name(),
                  c.descriptor(),
                  transformAll(c.args(), f));
          case New n -> new New(n.type(), n.constructor(), transformAll(n.args(), f));
          case NewArray n -> new NewArray(n.type(), transformAll(n.dimensions(), f));
          case ArrayLiteral n -> new ArrayLiteral(n.type(), transformAll(n.elements(), f));
          case InstanceOf i -> new InstanceOf(transform(i.operand(), f), i.checked(), i.binding());
          case Conditional c ->
              new Conditional(
                  transform(c.condition(), f),
                  transform(c.whenTrue(), f),
                  transform(c.whenFalse(), f),
                  c.type());
          case Compare c ->
              new Compare(transform(c.left(), f), transform(c.right(), f), c.nanGreater());
          case Lambda l ->
              new Lambda(
                  l.type(),
                  l.samName(),
                  l.samDescriptor(),
                  l.implementation(),
                  transformAll(l.captured(), f));
          case LambdaExpr l -> l;
          case MethodRef r ->
              new MethodRef(
                  r.type(),
                  r.receiver() == null ? null : transform(r.receiver(), f),
                  r.owner(),
                  r.name());
          case RecordMethod r -> r;
          case TypePattern p ->
              new TypePattern(
                  p.patternType(), p.binding(), p.guard() == null ? null : transform(p.guard(), f));
          case TypeSwitchIndex t ->
              new TypeSwitchIndex(transform(t.subject(), f), transform(t.restart(), f), t.labels());
          case GenericCast g -> new GenericCast(g.target(), g.erased(), transform(g.operand(), f));
          case SwitchExpr s ->
              new SwitchExpr(
                  transform(s.selector(), f),
                  s.arms().stream()
                      .map(
                          a ->
                              new SwitchExpr.Arm(
                                  a.labels(),
                                  a.isDefault(),
                                  Stmts.mapAllBlocks(
                                      a.body(),
                                      block ->
                                          block.stream()
                                              .map(
                                                  st ->
                                                      Stmts.mapExpressions(
                                                          st, x -> transform(x, f)))
                                              .toList()),
                                  a.value() == null ? null : transform(a.value(), f)))
                      .toList(),
                  s.type());
        };
    return f.apply(rebuilt);
  }

  /**
   * Joins operands as Java's string concatenation does. The result must be a string from the start,
   * so an empty string is placed first when the leading operand is not already one.
   */
  public static Expr concatenate(final List<Expr> operands) {
    final boolean startsWithString =
        operands.size() > 1 && operands.get(0).type().equals(Types.STRING);
    Expr result = startsWithString ? operands.get(0) : new Literal("", Types.STRING);
    for (int i = startsWithString ? 1 : 0; i < operands.size(); i++) {
      result = new Binary(BinaryOp.ADD, result, operands.get(i), Types.STRING);
    }
    return result;
  }

  public static List<Expr> transformAll(final List<Expr> list, final UnaryOperator<Expr> f) {
    return list.stream().map(x -> transform(x, f)).toList();
  }

  /** Logical negation that keeps IEEE-754 semantics for floating-point comparisons. */
  public static Expr negate(final Expr e) {
    if (e instanceof Unary u && u.op() == UnaryOp.NOT) {
      return u.operand();
    }
    if (e instanceof Literal l && l.value() instanceof Boolean b) {
      return new Literal(!b, Types.BOOLEAN);
    }
    if (e instanceof Binary b) {
      if (b.op() == BinaryOp.LAND) {
        return new Binary(BinaryOp.LOR, negate(b.left()), negate(b.right()), Types.BOOLEAN);
      }
      if (b.op() == BinaryOp.LOR) {
        return new Binary(BinaryOp.LAND, negate(b.left()), negate(b.right()), Types.BOOLEAN);
      }
      if (b.op().isComparison()) {
        final boolean floating = isFloating(b.left().type()) || isFloating(b.right().type());
        final boolean ordering = b.op() != BinaryOp.EQ && b.op() != BinaryOp.NE;
        if (!(floating && ordering)) {
          return new Binary(b.op().negated(), b.left(), b.right(), Types.BOOLEAN);
        }
      }
    }
    return new Unary(UnaryOp.NOT, e, Types.BOOLEAN);
  }

  public static boolean isFloating(final ClassDesc t) {
    return t.equals(Types.FLOAT) || t.equals(Types.DOUBLE);
  }

  /**
   * Adapts a value to the type a context requires. Contexts: assignments and returns accept
   * implicit narrowing of int constants; arguments need exact primitive types to pick the right
   * overload.
   */
  public static Expr coerce(final Expr e, final ClassDesc target, final boolean argumentContext) {
    if (!target.isPrimitive() || e.type().equals(target)) {
      return e;
    }
    if (e instanceof Literal l && l.value() instanceof Integer i && Types.isIntLike(e.type())) {
      if (target.equals(Types.BOOLEAN)) {
        return new Literal(i != 0, Types.BOOLEAN);
      }
      if (target.equals(Types.CHAR)) {
        return new Literal((char) (int) i, Types.CHAR);
      }
      if (target.equals(Types.BYTE) || target.equals(Types.SHORT)) {
        return argumentContext ? new Cast(target, e) : new Literal(i, target);
      }
      if (target.equals(Types.INT)) {
        return new Literal(i, Types.INT);
      }
    }
    if (target.equals(Types.BOOLEAN) || e.type().equals(Types.BOOLEAN)) {
      return e;
    }
    if (argumentContext && Types.isNumeric(e.type()) && Types.isNumeric(target)) {
      return new Cast(target, e);
    }
    return e;
  }
}
