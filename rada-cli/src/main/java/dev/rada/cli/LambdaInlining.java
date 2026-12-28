package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.LambdaExpr;
import dev.rada.ir.Expr.MethodRef;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Handle;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import dev.rada.printer.ClassUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * javac compiles a lambda body into a synthetic method of the enclosing class and replaces the
 * lambda by an invokedynamic. This puts the body back at the place of the lambda and turns
 * references to ordinary methods into method references.
 */
final class LambdaInlining {
  private final ClassIr owner;
  private final Map<String, ClassUnit.MethodSource> byKey = new HashMap<>();
  private Map<Variable, dev.rada.ir.GenericType> collected = new HashMap<>();

  private LambdaInlining(final ClassIr owner, final List<ClassUnit.MethodSource> sources) {
    this.owner = owner;
    for (final ClassUnit.MethodSource s : sources) {
      byKey.put(key(s.method().name(), s.method().descriptor().descriptorString()), s);
    }
  }

  static List<ClassUnit.MethodSource> apply(
      final ClassIr owner, final List<ClassUnit.MethodSource> sources) {
    final LambdaInlining inlining = new LambdaInlining(owner, sources);
    final List<ClassUnit.MethodSource> result = new ArrayList<>();
    for (final ClassUnit.MethodSource s : sources) {
      if (s.body() == null || s.method().name().startsWith("lambda$")) {
        result.add(s);
        continue;
      }
      inlining.collected = new HashMap<>(s.genericTypes());
      final List<Stmt> resolved = inlining.resolve(s.body(), names(s));
      result.add(s.withBody(resolved).withGenericTypes(inlining.collected));
    }
    return result;
  }

  private static String key(final String name, final String descriptor) {
    return name + descriptor;
  }

  private static Set<String> names(final ClassUnit.MethodSource s) {
    final Set<String> used = new HashSet<>(s.parameterNames());
    used.add("this");
    collectVariables(s.body(), used);
    return used;
  }

  private static void collectVariables(final List<Stmt> body, final Set<String> into) {
    Stmts.forEachStatement(
        body,
        stmt -> {
          if (stmt instanceof Stmt.Declare d) {
            into.add(d.variable().name());
          }
          if (stmt instanceof Stmt.ForEach f) {
            into.add(f.variable().name());
          }
          if (stmt instanceof Stmt.Try t) {
            t.catches().forEach(c -> into.add(c.variable().name()));
          }
          for (final Expr e : Stmts.expressions(stmt)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var v) {
                    into.add(v.variable().name());
                  }
                  return x;
                });
          }
        });
  }

  // ---------------------------------------------------------------------------------------------

  private List<Stmt> resolve(final List<Stmt> body, final Set<String> enclosingNames) {
    final List<Stmt> replaced =
        rewrite(body, e -> e instanceof Expr.Lambda l ? replace(l, enclosingNames) : e);
    return dropNullChecks(replaced);
  }

  private Expr replace(final Expr.Lambda lambda, final Set<String> enclosingNames) {
    final Handle handle = lambda.implementation();
    final ClassUnit.MethodSource impl =
        handle.owner().equals(owner.type()) && handle.name().startsWith("lambda$")
            ? byKey.get(key(handle.name(), handle.descriptor().descriptorString()))
            : null;
    if (impl != null && impl.body() != null) {
      return inline(lambda, impl, enclosingNames);
    }
    return methodReference(lambda);
  }

  private Expr methodReference(final Expr.Lambda lambda) {
    final Handle handle = lambda.implementation();
    final Expr receiver =
        handle.kind() == Handle.Kind.VIRTUAL || handle.kind() == Handle.Kind.SPECIAL
            ? (lambda.captured().isEmpty() ? null : lambda.captured().get(0))
            : null;
    return new MethodRef(lambda.type(), receiver, handle.owner(), handle.name());
  }

  private Expr inline(
      final Expr.Lambda lambda,
      final ClassUnit.MethodSource impl,
      final Set<String> enclosingNames) {
    final Handle handle = lambda.implementation();
    final var parameters = impl.method().body().parameters();
    final boolean hasReceiver = handle.kind() != Handle.Kind.STATIC;
    final List<Expr> captured = lambda.captured();
    final int capturedParameters = captured.size() - (hasReceiver ? 1 : 0);

    final Map<Variable, Expr> substitution = new HashMap<>();
    for (int i = 0; i < capturedParameters; i++) {
      substitution.put(parameters.get(i), captured.get(i + (hasReceiver ? 1 : 0)));
    }
    final List<Variable> lambdaParameters =
        new ArrayList<>(parameters.subList(capturedParameters, parameters.size()));

    final Set<String> taken = new HashSet<>(enclosingNames);
    final Map<Variable, Variable> renames = new HashMap<>();
    final Set<Variable> own = new java.util.LinkedHashSet<>(lambdaParameters);
    collectDeclared(impl.body(), own);
    for (final Variable v : own) {
      if (taken.contains(v.name())) {
        renames.put(v, v.renamed(fresh(v.name(), taken)));
      }
      taken.add(renames.getOrDefault(v, v).name());
    }

    final List<Stmt> resolved = resolve(impl.body(), taken);
    impl.genericTypes()
        .forEach(
            (variable, generic) ->
                collected.put(renames.getOrDefault(variable, variable), generic));
    final UnaryOperator<Expr> substitute =
        e -> {
          if (e instanceof Var v) {
            if (substitution.containsKey(v.variable())) {
              return substitution.get(v.variable());
            }
            if (renames.containsKey(v.variable())) {
              return new Var(renames.get(v.variable()));
            }
          }
          return e;
        };
    List<Stmt> body = rewrite(resolved, substitute);
    body = renameDeclarations(body, renames);
    if (!body.isEmpty()
        && body.get(body.size() - 1) instanceof Stmt.Return r
        && r.value() == null) {
      body = body.subList(0, body.size() - 1);
    }
    List<Variable> renamedParameters =
        lambdaParameters.stream().map(p -> renames.getOrDefault(p, p)).toList();
    if (collected.isEmpty()) {
      // No generic information: the functional interface is raw, so its parameters are erased
      // types. Bind each to the type the body expects with an explicit cast.
      final List<Variable> erased = new ArrayList<>();
      final List<Stmt> prefix = new ArrayList<>();
      for (int i = 0; i < renamedParameters.size(); i++) {
        final Variable declared = renamedParameters.get(i);
        final var samType = lambda.samDescriptor().parameterType(i);
        if (declared.type().isPrimitive() || declared.type().equals(samType)) {
          erased.add(declared);
        } else {
          final Variable raw = new Variable(fresh("o" + i, taken), samType, false);
          taken.add(raw.name());
          erased.add(raw);
          prefix.add(new Stmt.Declare(declared, new Expr.Cast(declared.type(), new Var(raw))));
        }
      }
      renamedParameters = erased;
      if (!prefix.isEmpty()) {
        prefix.addAll(body);
        body = prefix;
      }
    }
    return new LambdaExpr(lambda.type(), renamedParameters, body);
  }

  private static void collectDeclared(final List<Stmt> body, final Set<Variable> into) {
    Stmts.forEachStatement(
        body,
        s -> {
          if (s instanceof Stmt.Declare d) {
            into.add(d.variable());
          }
          if (s instanceof Stmt.ForEach f) {
            into.add(f.variable());
          }
          if (s instanceof Stmt.Try t) {
            t.catches().forEach(c -> into.add(c.variable()));
          }
        });
  }

  private static String fresh(final String base, final Set<String> taken) {
    int n = 2;
    while (taken.contains(base + n)) {
      n++;
    }
    return base + n;
  }

  private static List<Stmt> renameDeclarations(
      final List<Stmt> body, final Map<Variable, Variable> renames) {
    if (renames.isEmpty()) {
      return body;
    }
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        switch (s) {
                          case Stmt.Declare d when renames.containsKey(d.variable()) ->
                              new Stmt.Declare(renames.get(d.variable()), d.init());
                          case Stmt.ForEach f when renames.containsKey(f.variable()) ->
                              new Stmt.ForEach(renames.get(f.variable()), f.iterable(), f.body());
                          case Stmt.Try t ->
                              new Stmt.Try(
                                  t.resources(),
                                  t.body(),
                                  t.catches().stream()
                                      .map(
                                          c ->
                                              new Stmt.CatchClause(
                                                  c.types(),
                                                  renames.getOrDefault(c.variable(), c.variable()),
                                                  c.body()))
                                      .toList(),
                                  t.finallyBlock());
                          default -> s;
                        })
                .toList());
  }

  /** Applies f bottom-up to every expression, including those inside nested lambda bodies. */
  private static List<Stmt> rewrite(final List<Stmt> body, final UnaryOperator<Expr> f) {
    final UnaryOperator<Expr> withLambdas =
        new UnaryOperator<>() {
          @Override
          public Expr apply(final Expr e) {
            if (e instanceof LambdaExpr l) {
              return f.apply(new LambdaExpr(l.type(), l.parameters(), rewrite(l.body(), f)));
            }
            return f.apply(e);
          }
        };
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(s -> Stmts.mapExpressions(s, e -> Exprs.transform(e, withLambdas)))
                .toList());
  }

  /** x::m is compiled with a requireNonNull(x) in front, which the source does not have. */
  private static List<Stmt> dropNullChecks(final List<Stmt> body) {
    return Stmts.mapAllBlocks(
        body,
        block -> {
          final List<Stmt> result = new ArrayList<>(block);
          for (int i = 0; i + 1 < result.size(); i++) {
            if (result.get(i) instanceof Stmt.ExprStmt e
                && e.expr() instanceof Call c
                && c.kind() == CallKind.STATIC
                && c.name().equals("requireNonNull")
                && c.owner().descriptorString().equals("Ljava/util/Objects;")
                && c.args().size() == 1
                && hasReceiver(result.get(i + 1), c.args().get(0))) {
              result.remove(i);
              i--;
            }
          }
          return result;
        });
  }

  private static boolean hasReceiver(final Stmt s, final Expr receiver) {
    final boolean[] found = {false};
    for (final Expr e : Stmts.expressions(s)) {
      Exprs.transform(
          e,
          x -> {
            if (x instanceof MethodRef r && receiver.equals(r.receiver())) {
              found[0] = true;
            }
            return x;
          });
    }
    return found[0];
  }
}
