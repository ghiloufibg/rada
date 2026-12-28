package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import dev.rada.printer.ClassUnit;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A record declares its components in the header and gets fields, accessors, a canonical
 * constructor and toString, hashCode and equals for free. Members that are exactly what the
 * compiler would write are left out; a canonical constructor that validates becomes a compact
 * constructor.
 */
final class RecordRecovery {
  private RecordRecovery() {}

  static List<ClassUnit.MethodSource> recover(
      final ClassIr ir, final List<ClassUnit.MethodSource> methods) {
    final List<ClassUnit.MethodSource> result = new ArrayList<>();
    for (final ClassUnit.MethodSource source : methods) {
      if (isGeneratedObjectMethod(source) || isAccessor(ir, source)) {
        continue;
      }
      if (source.method().name().equals("<init>") && isCanonical(ir, source)) {
        final ClassUnit.MethodSource constructor = canonical(ir, source);
        if (constructor != null) {
          result.add(constructor);
        }
        continue;
      }
      result.add(source);
    }
    return result;
  }

  private static boolean isGeneratedObjectMethod(final ClassUnit.MethodSource source) {
    return source.body() != null
        && source.body().size() == 1
        && source.body().get(0) instanceof Stmt.Return r
        && r.value() instanceof Expr.RecordMethod;
  }

  private static boolean isAccessor(final ClassIr ir, final ClassUnit.MethodSource source) {
    final ClassIr.MethodIr m = source.method();
    return ir.recordComponents().stream().anyMatch(c -> c.name().equals(m.name()))
        && m.descriptor().parameterCount() == 0
        && source.body() != null
        && source.body().size() == 1
        && source.body().get(0) instanceof Stmt.Return r
        && r.value() instanceof Expr.FieldGet f
        && f.name().equals(m.name());
  }

  private static boolean isCanonical(final ClassIr ir, final ClassUnit.MethodSource source) {
    final List<ClassDesc> parameters = source.method().descriptor().parameterList();
    final List<ClassDesc> components = ir.recordComponents().stream().map(c -> c.type()).toList();
    return parameters.equals(components);
  }

  /** Returns null when the constructor is the implicit one, else a compact constructor. */
  private static ClassUnit.MethodSource canonical(
      final ClassIr ir, final ClassUnit.MethodSource source) {
    if (source.body() == null || source.method().body() == null) {
      return source;
    }
    final List<Stmt> body = new ArrayList<>(source.body());
    if (!body.isEmpty()
        && body.get(body.size() - 1) instanceof Stmt.Return r
        && r.value() == null) {
      body.remove(body.size() - 1);
    }
    final int components = ir.recordComponents().size();
    if (body.size() < components) {
      return source;
    }
    final List<Stmt> assignments = body.subList(body.size() - components, body.size());
    final var parameters = source.method().body().parameters();
    for (int i = 0; i < components; i++) {
      final String name = ir.recordComponents().get(i).name();
      if (!(assignments.get(i) instanceof Stmt.Assign a)
          || !(a.target() instanceof Expr.FieldGet f)
          || !f.name().equals(name)
          || !(a.value() instanceof Expr.Var v)
          || !v.variable().equals(parameters.get(i))) {
        return withComponentNames(ir, source);
      }
    }
    final List<Stmt> validation =
        new ArrayList<>(body.subList(0, body.size() - components))
            .stream().filter(s -> !isSuperCall(s)).toList();
    if (validation.isEmpty()) {
      return null;
    }
    final Map<Variable, Variable> rename = new HashMap<>();
    for (int i = 0; i < components; i++) {
      rename.put(parameters.get(i), parameters.get(i).renamed(ir.recordComponents().get(i).name()));
    }
    final List<Stmt> renamed =
        Stmts.mapAllBlocks(
            validation,
            block ->
                block.stream()
                    .map(
                        s ->
                            Stmts.mapExpressions(
                                s,
                                e ->
                                    Exprs.transform(
                                        e,
                                        x ->
                                            x instanceof Expr.Var v
                                                    && rename.containsKey(v.variable())
                                                ? new Expr.Var(rename.get(v.variable()))
                                                : x)))
                    .toList());
    return new ClassUnit.MethodSource(
        source.method(),
        source.parameterNames(),
        renamed,
        source.failure(),
        source.method().descriptor().parameterCount(),
        true,
        source.genericTypes());
  }

  /**
   * An explicit canonical constructor must name its parameters like the components. Without a
   * LocalVariableTable they are arg0, arg1, so they are renamed throughout the body.
   */
  private static ClassUnit.MethodSource withComponentNames(
      final ClassIr ir, final ClassUnit.MethodSource source) {
    final var parameters = source.method().body().parameters();
    final Map<Variable, Variable> rename = new HashMap<>();
    final List<String> names = new ArrayList<>();
    for (int i = 0; i < parameters.size(); i++) {
      final String component = ir.recordComponents().get(i).name();
      rename.put(parameters.get(i), parameters.get(i).renamed(component));
      names.add(component);
    }
    final List<Stmt> renamed =
        Stmts.mapAllBlocks(
            source.body(),
            block ->
                block.stream()
                    .map(
                        s ->
                            Stmts.mapExpressions(
                                s,
                                e ->
                                    Exprs.transform(
                                        e,
                                        x ->
                                            x instanceof Expr.Var v
                                                    && rename.containsKey(v.variable())
                                                ? new Expr.Var(rename.get(v.variable()))
                                                : x)))
                    .toList());
    return new ClassUnit.MethodSource(
        source.method(),
        names,
        renamed,
        source.failure(),
        source.hiddenParameters(),
        false,
        source.genericTypes());
  }

  private static boolean isSuperCall(final Stmt s) {
    return s instanceof Stmt.ExprStmt e
        && e.expr() instanceof Expr.Call c
        && c.kind() == CallKind.SUPER_CONSTRUCTOR;
  }
}
