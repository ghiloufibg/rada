package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The descriptor of an invocation names the overload javac chose, but source code resolves it from
 * the static types of the arguments. When another overload with the same arity would accept the
 * arguments too, an upcast that javac left implicit (for example to Object) decides which method is
 * called, so it has to be written out.
 */
final class OverloadCasts {
  private final Map<String, ClassIr> classes;

  OverloadCasts(final Map<String, ClassIr> classes) {
    this.classes = classes;
  }

  List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(s -> Stmts.mapExpressions(s, e -> Exprs.transform(e, this::fix)))
                .toList());
  }

  private Expr fix(final Expr e) {
    if (e instanceof New n && !n.args().isEmpty()) {
      final New stripped = withoutAccessorArgument(n);
      final List<Expr> args =
          castArguments(stripped.type(), "<init>", stripped.constructor(), stripped.args());
      return args == stripped.args() ? stripped : new New(n.type(), stripped.constructor(), args);
    }
    if (e instanceof Call c && isConstructorCall(c) && !c.args().isEmpty()) {
      final Call stripped = withoutAccessorArgument(c);
      final List<Expr> args =
          castArguments(stripped.owner(), "<init>", stripped.descriptor(), stripped.args());
      return args == stripped.args()
          ? stripped
          : new Call(c.kind(), c.target(), c.owner(), c.name(), stripped.descriptor(), args);
    }
    if (e instanceof Call c && hasArguments(c)) {
      final List<Expr> args = castArguments(c.owner(), c.name(), c.descriptor(), c.args());
      return args == c.args()
          ? c
          : new Call(c.kind(), c.target(), c.owner(), c.name(), c.descriptor(), args);
    }
    return e;
  }

  private static boolean isConstructorCall(final Call c) {
    return c.kind() == CallKind.THIS_CONSTRUCTOR || c.kind() == CallKind.SUPER_CONSTRUCTOR;
  }

  /**
   * Before nestmates (Java 11), a private constructor used by another class is reached through a
   * synthetic one that takes an extra null of an anonymous class type ({@code Outer$1}) so that its
   * signature differs. Source calls the private constructor directly, without that argument.
   */
  private static boolean isAccessorMarker(final ClassDesc type, final Expr argument) {
    final String name = type.descriptorString();
    final int dollar = name.lastIndexOf('$');
    return dollar > 0
        && name.substring(dollar + 1, name.length() - 1).chars().allMatch(Character::isDigit)
        && argument instanceof Literal l
        && l.value() == null;
  }

  private static New withoutAccessorArgument(final New n) {
    final int last = n.args().size() - 1;
    if (!isAccessorMarker(n.constructor().parameterType(last), n.args().get(last))) {
      return n;
    }
    return new New(
        n.type(), n.constructor().dropParameterTypes(last, last + 1), n.args().subList(0, last));
  }

  private static Call withoutAccessorArgument(final Call c) {
    final int last = c.args().size() - 1;
    if (!isAccessorMarker(c.descriptor().parameterType(last), c.args().get(last))) {
      return c;
    }
    return new Call(
        c.kind(),
        c.target(),
        c.owner(),
        c.name(),
        c.descriptor().dropParameterTypes(last, last + 1),
        c.args().subList(0, last));
  }

  private static boolean hasArguments(final Call c) {
    return !c.args().isEmpty()
        && c.kind() != CallKind.THIS_CONSTRUCTOR
        && c.kind() != CallKind.SUPER_CONSTRUCTOR;
  }

  private List<Expr> castArguments(
      final ClassDesc owner,
      final String name,
      final MethodTypeDesc chosen,
      final List<Expr> args) {
    final List<ClassDesc> parameters = chosen.parameterList();
    boolean needed = false;
    for (final List<ClassDesc> other : overloads(owner, name, parameters.size())) {
      if (!other.equals(parameters) && accepts(other, args)) {
        needed = true;
        break;
      }
    }
    if (!needed) {
      return args;
    }
    final List<Expr> result = new ArrayList<>(args.size());
    for (int i = 0; i < args.size(); i++) {
      final Expr arg = args.get(i);
      final ClassDesc parameter = parameters.get(i);
      final boolean castable =
          !parameter.isPrimitive()
              && !arg.type().equals(parameter)
              && !arg.type().isPrimitive()
              && !(arg instanceof Cast c && c.type().equals(parameter));
      result.add(castable ? new Cast(parameter, arg) : arg);
    }
    return result;
  }

  private boolean accepts(final List<ClassDesc> parameters, final List<Expr> args) {
    for (int i = 0; i < parameters.size(); i++) {
      final ClassDesc argument = args.get(i).type();
      final ClassDesc parameter = parameters.get(i);
      if (argument.isPrimitive() || parameter.isPrimitive()) {
        if (!argument.equals(parameter) && !(parameter.isPrimitive() && argument.isPrimitive())) {
          return false;
        }
        continue;
      }
      if (args.get(i) instanceof Literal l && l.value() == null) {
        continue;
      }
      if (!isAssignable(argument, parameter)) {
        return false;
      }
    }
    return true;
  }

  // ---- hierarchy and overload lookup ------------------------------------------------------------

  /** Parameter lists of every method or constructor with this name and arity that is visible. */
  private List<List<ClassDesc>> overloads(
      final ClassDesc owner, final String name, final int arity) {
    final List<List<ClassDesc>> result = new ArrayList<>();
    final java.util.Set<String> visited = new java.util.HashSet<>();
    collect(owner, name, arity, result, visited);
    return result;
  }

  private void collect(
      final ClassDesc type,
      final String name,
      final int arity,
      final List<List<ClassDesc>> out,
      final java.util.Set<String> visited) {
    if (type == null || !visited.add(type.descriptorString())) {
      return;
    }
    final ClassIr known = classes.get(Types.internalName(type));
    if (known != null) {
      for (final ClassIr.MethodIr m : known.methods()) {
        if (m.name().equals(name) && m.descriptor().parameterCount() == arity) {
          out.add(m.descriptor().parameterList());
        }
      }
      if (!name.equals("<init>")) {
        collect(known.superclass(), name, arity, out, visited);
        known.interfaces().forEach(i -> collect(i, name, arity, out, visited));
      }
      return;
    }
    final Class<?> loaded = load(type);
    if (loaded == null) {
      return;
    }
    if (name.equals("<init>")) {
      for (final Constructor<?> k : loaded.getDeclaredConstructors()) {
        if (k.getParameterCount() == arity) {
          out.add(describe(k.getParameterTypes()));
        }
      }
      return;
    }
    final List<Method> methods = new ArrayList<>(List.of(loaded.getMethods()));
    methods.addAll(List.of(loaded.getDeclaredMethods()));
    for (final Method m : methods) {
      if (m.getName().equals(name)
          && m.getParameterCount() == arity
          && !m.isBridge()
          && !m.isSynthetic()
          && !hasTypeVariableParameter(m.getGenericParameterTypes())) {
        out.add(describe(m.getParameterTypes()));
      }
    }
  }

  /** A parameter such as E or T[] is the same method as its erased counterpart, not an overload. */
  private static boolean hasTypeVariableParameter(final java.lang.reflect.Type[] types) {
    for (final java.lang.reflect.Type t : types) {
      if (t instanceof java.lang.reflect.TypeVariable
          || (t instanceof java.lang.reflect.GenericArrayType)) {
        return true;
      }
    }
    return false;
  }

  private static List<ClassDesc> describe(final Class<?>[] types) {
    final List<ClassDesc> result = new ArrayList<>(types.length);
    for (final Class<?> t : types) {
      result.add(ClassDesc.ofDescriptor(t.descriptorString()));
    }
    return result;
  }

  private static Class<?> load(final ClassDesc type) {
    final String name = type.descriptorString();
    if (!name.startsWith("Ljava/") && !name.startsWith("Ljavax/")) {
      return null;
    }
    try {
      return Class.forName(
          name.substring(1, name.length() - 1).replace('/', '.'),
          false,
          ClassLoader.getPlatformClassLoader());
    } catch (final ClassNotFoundException | LinkageError e) {
      return null;
    }
  }

  /** Unknown relationships count as assignable, so an unresolvable type only adds a cast. */
  private boolean isAssignable(final ClassDesc from, final ClassDesc to) {
    if (from.equals(to) || to.descriptorString().equals("Ljava/lang/Object;")) {
      return true;
    }
    if (from.isArray() || to.isArray()) {
      return from.isArray()
          && to.isArray()
          && !from.componentType().isPrimitive()
          && !to.componentType().isPrimitive()
          && isAssignable(from.componentType(), to.componentType());
    }
    final ClassIr known = classes.get(Types.internalName(from));
    if (known != null) {
      if (known.superclass() != null && isAssignable(known.superclass(), to)) {
        return true;
      }
      return known.interfaces().stream().anyMatch(i -> isAssignable(i, to));
    }
    final Class<?> source = load(from);
    final Class<?> target = load(to);
    if (source != null && target != null) {
      return target.isAssignableFrom(source);
    }
    return source == null;
  }
}
