package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.Map;

/**
 * Boxing and unboxing are explicit valueOf and xxxValue calls in bytecode. They are dropped where
 * the language performs the same conversion implicitly and no overload or reference comparison can
 * tell the difference.
 */
public final class AutoboxingCleanup {
  private static final Map<String, ClassDesc> UNBOXED =
      Map.of(
          "intValue", Types.INT,
          "longValue", Types.LONG,
          "doubleValue", Types.DOUBLE,
          "floatValue", Types.FLOAT,
          "shortValue", Types.SHORT,
          "byteValue", Types.BYTE,
          "charValue", Types.CHAR,
          "booleanValue", Types.BOOLEAN);

  private static final Map<String, ClassDesc> BOXES =
      Map.of(
          "Ljava/lang/Integer;", Types.INT,
          "Ljava/lang/Long;", Types.LONG,
          "Ljava/lang/Double;", Types.DOUBLE,
          "Ljava/lang/Float;", Types.FLOAT,
          "Ljava/lang/Short;", Types.SHORT,
          "Ljava/lang/Byte;", Types.BYTE,
          "Ljava/lang/Character;", Types.CHAR,
          "Ljava/lang/Boolean;", Types.BOOLEAN);

  private AutoboxingCleanup() {}

  public static List<Stmt> apply(final List<Stmt> body, final ClassDesc returnType) {
    return Stmts.mapAllBlocks(
        body, block -> block.stream().map(s -> statement(s, returnType)).toList());
  }

  private static Stmt statement(final Stmt s, final ClassDesc returnType) {
    final Stmt inner =
        Stmts.mapExpressions(s, e -> Exprs.transform(e, AutoboxingCleanup::operands));
    return switch (inner) {
      case Stmt.Return r when r.value() != null -> new Stmt.Return(convert(r.value(), returnType));
      case Stmt.Assign a -> new Stmt.Assign(a.target(), convert(a.value(), a.target().type()));
      case Stmt.Declare d when d.init() != null ->
          new Stmt.Declare(d.variable(), convert(d.init(), d.variable().type()));
      case Stmt.If i -> new Stmt.If(unbox(i.condition()), i.thenBranch(), i.elseBranch());
      case Stmt.While w -> new Stmt.While(unbox(w.condition()), w.body());
      default -> inner;
    };
  }

  /** Operands of arithmetic and relational operators are unboxed by the language anyway. */
  private static Expr operands(final Expr e) {
    if (e instanceof Binary b) {
      return switch (b.op()) {
        case ADD, SUB, MUL, DIV, REM, SHL, SHR, USHR, AND, OR, XOR, LT, LE, GT, GE, LAND, LOR ->
            b.type().equals(Types.STRING)
                ? e
                : new Binary(b.op(), unbox(b.left()), unbox(b.right()), b.type());
        case EQ, NE -> equality(b);
        default -> e;
      };
    }
    if (e instanceof Unary u) {
      return new Unary(u.op(), unbox(u.operand()), u.type());
    }
    return e;
  }

  /** a.intValue() == b.intValue() compares numbers; a == b would compare references. */
  private static Expr equality(final Binary b) {
    final boolean leftUnboxed = unbox(b.left()) != b.left();
    final boolean rightUnboxed = unbox(b.right()) != b.right();
    final boolean otherIsPrimitive =
        (leftUnboxed && b.right().type().isPrimitive() && !rightUnboxed)
            || (rightUnboxed && b.left().type().isPrimitive() && !leftUnboxed);
    return otherIsPrimitive ? new Binary(b.op(), unbox(b.left()), unbox(b.right()), b.type()) : b;
  }

  private static Expr convert(final Expr value, final ClassDesc target) {
    if (target.isPrimitive()) {
      final Expr unboxed = unbox(value);
      return unboxed != value && unboxed.type().equals(target) ? unboxed : value;
    }
    return box(value, target);
  }

  /** x.intValue() is x when x has the matching box type. */
  private static Expr unbox(final Expr e) {
    if (e instanceof Call c
        && c.kind() == CallKind.VIRTUAL
        && c.args().isEmpty()
        && c.target() != null
        && UNBOXED.containsKey(c.name())
        && UNBOXED.get(c.name()).equals(BOXES.get(c.owner().descriptorString()))
        && c.target().type().equals(c.owner())) {
      return c.target();
    }
    return e;
  }

  /** Integer.valueOf(p) is p when the target is exactly the box type. */
  private static Expr box(final Expr e, final ClassDesc target) {
    if (e instanceof Call c
        && c.kind() == CallKind.STATIC
        && c.name().equals("valueOf")
        && c.args().size() == 1
        && c.owner().equals(target)
        && c.args().get(0).type().equals(BOXES.get(c.owner().descriptorString()))) {
      return c.args().get(0);
    }
    return e;
  }
}
