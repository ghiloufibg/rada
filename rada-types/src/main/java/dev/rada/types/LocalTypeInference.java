package dev.rada.types;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Without a LocalVariableTable every local of type boolean, byte, short or char looks like an int,
 * because the JVM computes with ints. A variable is given the narrow type when everything assigned
 * to it fits that type and some context needs exactly that type.
 */
public final class LocalTypeInference {
  private static final List<ClassDesc> NARROW =
      List.of(Types.BOOLEAN, Types.CHAR, Types.BYTE, Types.SHORT);

  private LocalTypeInference() {}

  public static List<Stmt> apply(final List<Stmt> body, final ClassDesc returnType) {
    final Set<Variable> candidates = new LinkedHashSet<>();
    final Map<Variable, List<Expr>> definitions = new HashMap<>();
    Stmts.forEachStatement(
        body,
        s -> {
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var v && isCandidate(v.variable())) {
                    candidates.add(v.variable());
                  }
                  return x;
                });
          }
          if (s instanceof Stmt.Assign a
              && a.target() instanceof Var t
              && isCandidate(t.variable())) {
            definitions.computeIfAbsent(t.variable(), k -> new ArrayList<>()).add(a.value());
          }
        });
    if (candidates.isEmpty()) {
      return body;
    }

    final Map<Variable, ClassDesc> inferred = new HashMap<>();
    boolean changed = true;
    while (changed) {
      changed = false;
      final Map<Variable, Set<ClassDesc>> demands = new HashMap<>();
      final Set<Variable> arithmetic = new HashSet<>();
      Stmts.forEachStatement(
          body, s -> collectDemands(s, returnType, inferred, demands, arithmetic));
      for (final Variable v : candidates) {
        if (inferred.containsKey(v)) {
          continue;
        }
        final Set<ClassDesc> wanted = demands.getOrDefault(v, Set.of());
        if (wanted.size() != 1) {
          continue;
        }
        final ClassDesc type = wanted.iterator().next();
        if (type.equals(Types.BOOLEAN) && arithmetic.contains(v)) {
          continue;
        }
        if (definitions.getOrDefault(v, List.of()).stream()
            .allMatch(d -> fits(d, type, inferred))) {
          inferred.put(v, type);
          changed = true;
        }
      }
    }
    return inferred.isEmpty() ? body : retype(body, inferred);
  }

  private static boolean isCandidate(final Variable v) {
    return v.type().equals(Types.INT)
        && !v.parameter()
        && (v.name().startsWith("local")
            || v.name().startsWith("tmp")
            || v.name().startsWith("stack"));
  }

  private static ClassDesc effective(final Expr e, final Map<Variable, ClassDesc> inferred) {
    return e instanceof Var v && inferred.containsKey(v.variable())
        ? inferred.get(v.variable())
        : e.type();
  }

  private static void demand(
      final Expr e, final ClassDesc type, final Map<Variable, Set<ClassDesc>> demands) {
    if (e instanceof Var v && NARROW.contains(type) && v.variable().type().equals(Types.INT)) {
      demands.computeIfAbsent(v.variable(), k -> new HashSet<>()).add(type);
    }
  }

  private static void collectDemands(
      final Stmt s,
      final ClassDesc returnType,
      final Map<Variable, ClassDesc> inferred,
      final Map<Variable, Set<ClassDesc>> demands,
      final Set<Variable> arithmetic) {
    switch (s) {
      case Stmt.Return r when r.value() != null -> demand(r.value(), returnType, demands);
      case Stmt.Assign a -> demand(a.value(), effective(a.target(), inferred), demands);
      default -> {}
    }
    for (final Expr e : Stmts.expressions(s)) {
      Exprs.transform(
          e,
          x -> {
            switch (x) {
              case Call c -> {
                for (int i = 0; i < c.args().size(); i++) {
                  demand(c.args().get(i), c.descriptor().parameterType(i), demands);
                }
              }
              case New n -> {
                for (int i = 0; i < n.args().size(); i++) {
                  demand(n.args().get(i), n.constructor().parameterType(i), demands);
                }
              }
              case Binary b -> binaryDemands(b, inferred, demands, arithmetic);
              case Unary u when u.op() == UnaryOp.NOT ->
                  demand(u.operand(), Types.BOOLEAN, demands);
              default -> {}
            }
            return x;
          });
    }
  }

  private static void binaryDemands(
      final Binary b,
      final Map<Variable, ClassDesc> inferred,
      final Map<Variable, Set<ClassDesc>> demands,
      final Set<Variable> arithmetic) {
    switch (b.op()) {
      case LAND, LOR -> {
        demand(b.left(), Types.BOOLEAN, demands);
        demand(b.right(), Types.BOOLEAN, demands);
      }
      case EQ, NE -> {
        final ClassDesc left = effective(b.left(), inferred);
        final ClassDesc right = effective(b.right(), inferred);
        if (NARROW.contains(left) && !(b.right() instanceof Literal)) {
          demand(b.right(), left, demands);
        }
        if (NARROW.contains(right) && !(b.left() instanceof Literal)) {
          demand(b.left(), right, demands);
        }
      }
      case AND, OR, XOR -> {
        final boolean boolish =
            b.type().equals(Types.BOOLEAN)
                || effective(b.left(), inferred).equals(Types.BOOLEAN)
                || effective(b.right(), inferred).equals(Types.BOOLEAN);
        if (boolish) {
          demand(b.left(), Types.BOOLEAN, demands);
          demand(b.right(), Types.BOOLEAN, demands);
        }
      }
      case ADD, SUB, MUL, DIV, REM, SHL, SHR, USHR, LT, LE, GT, GE -> markArithmetic(b, arithmetic);
      default -> {}
    }
  }

  private static void markArithmetic(final Binary b, final Set<Variable> arithmetic) {
    for (final Expr operand : List.of(b.left(), b.right())) {
      if (operand instanceof Var v) {
        arithmetic.add(v.variable());
      }
    }
  }

  private static boolean fits(
      final Expr definition, final ClassDesc type, final Map<Variable, ClassDesc> inferred) {
    if (effective(definition, inferred).equals(type)) {
      return true;
    }
    return switch (definition) {
      case Literal l when l.value() instanceof Integer i -> fitsLiteral(i, type);
      case Cast c -> c.type().equals(type);
      case Conditional c ->
          fits(c.whenTrue(), type, inferred) && fits(c.whenFalse(), type, inferred);
      case Binary b
          when type.equals(Types.BOOLEAN)
              && (b.op() == BinaryOp.AND || b.op() == BinaryOp.OR || b.op() == BinaryOp.XOR) ->
          fits(b.left(), type, inferred) && fits(b.right(), type, inferred);
      default -> false;
    };
  }

  private static boolean fitsLiteral(final int value, final ClassDesc type) {
    if (type.equals(Types.BOOLEAN)) {
      return value == 0 || value == 1;
    }
    if (type.equals(Types.CHAR)) {
      return value >= 0 && value <= Character.MAX_VALUE;
    }
    if (type.equals(Types.BYTE)) {
      return value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE;
    }
    return value >= Short.MIN_VALUE && value <= Short.MAX_VALUE;
  }

  private static List<Stmt> retype(final List<Stmt> body, final Map<Variable, ClassDesc> inferred) {
    final Map<Variable, Variable> replacement = new HashMap<>();
    inferred.forEach((v, t) -> replacement.put(v, v.withType(t)));
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        coerceAssignment(
                            Stmts.mapExpressions(
                                s, e -> Exprs.transform(e, x -> rewrite(x, replacement))),
                            replacement))
                .toList());
  }

  private static Expr rewrite(final Expr e, final Map<Variable, Variable> replacement) {
    if (e instanceof Var v && replacement.containsKey(v.variable())) {
      return new Var(replacement.get(v.variable()));
    }
    if (e instanceof Binary b && (b.op() == BinaryOp.EQ || b.op() == BinaryOp.NE)) {
      final Expr booleanSide = booleanOperand(b);
      if (booleanSide != null) {
        final Expr other = booleanSide == b.left() ? b.right() : b.left();
        if (other instanceof Literal l && l.value() instanceof Integer i && (i == 0 || i == 1)) {
          final boolean wantsTrue = (i == 1) == (b.op() == BinaryOp.EQ);
          return wantsTrue ? booleanSide : Exprs.negate(booleanSide);
        }
      }
    }
    return e;
  }

  private static Expr booleanOperand(final Binary b) {
    if (b.left() instanceof Var v && v.type().equals(Types.BOOLEAN)) {
      return b.left();
    }
    if (b.right() instanceof Var v && v.type().equals(Types.BOOLEAN)) {
      return b.right();
    }
    return null;
  }

  private static Stmt coerceAssignment(final Stmt s, final Map<Variable, Variable> replacement) {
    if (s instanceof Stmt.Assign a && a.target() instanceof Var t) {
      return new Stmt.Assign(a.target(), Exprs.coerce(a.value(), t.variable().type(), false));
    }
    if (s instanceof Stmt.Declare d && replacement.containsKey(d.variable())) {
      final Variable retyped = replacement.get(d.variable());
      return new Stmt.Declare(
          retyped, d.init() == null ? null : Exprs.coerce(d.init(), retyped.type(), false));
    }
    return s;
  }
}
