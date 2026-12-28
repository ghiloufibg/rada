package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.GenericCast;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.GenericType;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.List;
import java.util.Map;

/**
 * Generic code is compiled with its type variables erased, so assigning to a variable of type T
 * needs no cast in bytecode, but in source an expression of type Object or of the variable's bound
 * is not assignable to T. This puts the unchecked cast back wherever the target is a type variable.
 */
final class GenericCasts {
  private final Map<Variable, GenericType> locals;
  private final GenericType returnType;
  private final Map<String, GenericType> fields;
  private final ClassIr owner;

  private GenericCasts(
      final ClassIr owner,
      final Map<Variable, GenericType> locals,
      final GenericType returnType,
      final Map<String, GenericType> fields) {
    this.owner = owner;
    this.locals = locals;
    this.returnType = returnType;
    this.fields = fields;
  }

  static List<Stmt> apply(
      final ClassIr owner,
      final ClassIr.MethodIr method,
      final Map<Variable, GenericType> locals,
      final List<Stmt> body) {
    final Map<String, GenericType> fields = new java.util.HashMap<>();
    for (final ClassIr.FieldIr f : owner.fields()) {
      if (f.signature() != null) {
        fields.put(f.name(), f.signature());
      }
    }
    final GenericType returnType =
        method.signature() != null ? method.signature().returnType() : null;
    final GenericCasts casts = new GenericCasts(owner, locals, returnType, fields);
    return Stmts.mapAllBlocks(body, block -> block.stream().map(casts::statement).toList());
  }

  private Stmt statement(final Stmt s) {
    return switch (s) {
      case Stmt.Return r when r.value() != null && isTypeVariable(returnType) ->
          new Stmt.Return(cast(returnType, r.value()));
      case Stmt.Declare d when d.init() != null && isTypeVariable(locals.get(d.variable())) ->
          new Stmt.Declare(d.variable(), cast(locals.get(d.variable()), d.init()));
      case Stmt.Assign a -> new Stmt.Assign(a.target(), assigned(a.target(), a.value()));
      default -> s;
    };
  }

  private Expr assigned(final Expr target, final Expr value) {
    final GenericType declared =
        switch (target) {
          case Var v -> locals.get(v.variable());
          case FieldGet f when f.owner().equals(owner.type()) -> fields.get(f.name());
          default -> null;
        };
    return isTypeVariable(declared) ? cast(declared, value) : value;
  }

  /** The erased bytecode type of these needs an explicit unchecked cast to be assignable. */
  private static boolean isTypeVariable(final GenericType type) {
    return type instanceof GenericType.TypeVariable
        || (type instanceof GenericType.ArrayType a && isGeneric(a.component()));
  }

  private static boolean isGeneric(final GenericType type) {
    return switch (type) {
      case GenericType.TypeVariable v -> true;
      case GenericType.ClassType c -> !c.arguments().isEmpty();
      case GenericType.ArrayType a -> isGeneric(a.component());
      default -> false;
    };
  }

  private Expr cast(final GenericType target, final Expr value) {
    if (value instanceof Literal l && l.value() == null) {
      return value;
    }
    if (value instanceof Var v && target.equals(locals.get(v.variable()))) {
      return value;
    }
    if (value instanceof FieldGet f
        && f.owner().equals(owner.type())
        && target.equals(fields.get(f.name()))) {
      return value;
    }
    // javac casts to the erasure of the bound; the source cast is to the variable itself
    final Expr operand = value instanceof Cast c ? c.operand() : value;
    return new GenericCast(target, value.type(), operand);
  }
}
