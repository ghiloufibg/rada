package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * A switch on an enum is compiled to a switch on its ordinal. When the enum is known, the ordinals
 * are turned back into the constants.
 */
public final class EnumSwitchRecovery {
  private EnumSwitchRecovery() {}

  /**
   * constants returns the constant names of an enum in declaration order, or null if unknown.
   * switchMaps returns, for a javac-generated {@code $SwitchMap$...} array, which constant each
   * number stands for, or null if unknown.
   */
  public static List<Stmt> apply(
      final List<Stmt> body,
      final Function<ClassDesc, List<String>> constants,
      final BiFunction<ClassDesc, String, Map<Integer, String>> switchMaps) {
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        Stmts.mapExpressions(
                            convert(s, constants, switchMaps),
                            e ->
                                Exprs.transform(
                                    e, x -> convertExpression(x, constants, switchMaps))))
                .toList());
  }

  private record Ordinal(Expr enumeration, List<String> names, ClassDesc type) {}

  private static Ordinal ordinal(
      final Expr selector,
      final Function<ClassDesc, List<String>> constants,
      final BiFunction<ClassDesc, String, Map<Integer, String>> switchMaps) {
    final Ordinal mapped = switchMapOrdinal(selector, switchMaps);
    if (mapped != null) {
      return mapped;
    }
    if (!(selector instanceof Call call)
        || call.kind() != CallKind.VIRTUAL
        || !call.name().equals("ordinal")
        || !call.args().isEmpty()
        || call.target() == null) {
      return null;
    }
    final List<String> names = constants.apply(call.owner());
    return names == null ? null : new Ordinal(call.target(), names, call.owner());
  }

  /** {@code $1.$SwitchMap$e[x.ordinal()]}: numbers handed out by javac instead of raw ordinals. */
  private static Ordinal switchMapOrdinal(
      final Expr selector, final BiFunction<ClassDesc, String, Map<Integer, String>> switchMaps) {
    if (!(selector instanceof Expr.ArrayGet get)
        || !(get.array() instanceof FieldGet table)
        || table.target() != null
        || !table.name().startsWith("$SwitchMap$")
        || !(get.index() instanceof Call call)
        || call.kind() != CallKind.VIRTUAL
        || !call.name().equals("ordinal")
        || call.target() == null) {
      return null;
    }
    final Map<Integer, String> numbers = switchMaps.apply(table.owner(), table.name());
    if (numbers == null || numbers.isEmpty()) {
      return null;
    }
    final int max = numbers.keySet().stream().mapToInt(Integer::intValue).max().getAsInt();
    final List<String> names = new ArrayList<>();
    for (int k = 0; k <= max; k++) {
      names.add(numbers.get(k));
    }
    return new Ordinal(call.target(), names, call.owner());
  }

  /** The constant for an ordinal label, or null when the label is not a known ordinal. */
  private static Expr constant(final Expr label, final Ordinal ordinal) {
    if (label instanceof Literal l
        && l.value() instanceof Integer k
        && k >= 0
        && k < ordinal.names().size()
        && ordinal.names().get(k) != null) {
      return new FieldGet(null, ordinal.type(), ordinal.names().get(k), ordinal.type());
    }
    return null;
  }

  private static Stmt convert(
      final Stmt s,
      final Function<ClassDesc, List<String>> constants,
      final BiFunction<ClassDesc, String, Map<Integer, String>> switchMaps) {
    if (!(s instanceof Stmt.Switch sw)) {
      return s;
    }
    final Ordinal ordinal = ordinal(sw.selector(), constants, switchMaps);
    if (ordinal == null) {
      return s;
    }
    final List<Stmt.SwitchCase> cases = new ArrayList<>();
    for (final Stmt.SwitchCase c : sw.cases()) {
      final List<Expr> labels = new ArrayList<>();
      for (final Expr label : c.labels()) {
        final Expr constant = constant(label, ordinal);
        if (constant == null) {
          return s;
        }
        labels.add(constant);
      }
      cases.add(new Stmt.SwitchCase(labels, c.isDefault(), c.body()));
    }
    return new Stmt.Switch(ordinal.enumeration(), cases);
  }

  private static Expr convertExpression(
      final Expr e,
      final Function<ClassDesc, List<String>> constants,
      final BiFunction<ClassDesc, String, Map<Integer, String>> switchMaps) {
    if (!(e instanceof Expr.SwitchExpr sw)) {
      return e;
    }
    final Ordinal ordinal = ordinal(sw.selector(), constants, switchMaps);
    if (ordinal == null) {
      return e;
    }
    final List<Expr.SwitchExpr.Arm> arms = new ArrayList<>();
    for (final Expr.SwitchExpr.Arm arm : sw.arms()) {
      final List<Expr> labels = new ArrayList<>();
      for (final Expr label : arm.labels()) {
        final Expr constant = constant(label, ordinal);
        if (constant == null) {
          return e;
        }
        labels.add(constant);
      }
      arms.add(new Expr.SwitchExpr.Arm(labels, arm.isDefault(), arm.body(), arm.value()));
    }
    return new Expr.SwitchExpr(ordinal.enumeration(), arms, sw.type());
  }
}
