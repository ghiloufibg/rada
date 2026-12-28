package dev.rada.printer;

import dev.rada.ir.GenericType;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Turns types into source names and collects the imports they need. */
final class TypeNamer {
  private final String currentPackage;
  private final Map<String, String> nestedParents;
  private final Map<String, String> nestedNames;
  private final Map<String, String> importsBySimpleName = new TreeMap<>();
  private final Map<String, String> claimed = new HashMap<>();
  private final java.util.Set<String> nestedSimpleNames;

  /**
   * @param nestedParents internal name of a member class to the internal name of its outer class
   * @param nestedNames internal name of a member class to its simple name
   */
  TypeNamer(
      final String currentPackage,
      final Map<String, String> nestedParents,
      final Map<String, String> nestedNames) {
    this.currentPackage = currentPackage;
    this.nestedParents = nestedParents;
    this.nestedNames = nestedNames;
    this.nestedSimpleNames = new java.util.HashSet<>(nestedNames.values());
  }

  Map<String, String> imports() {
    return importsBySimpleName;
  }

  String name(final ClassDesc type) {
    if (type.isPrimitive()) {
      return type.displayName();
    }
    if (type.isArray()) {
      return name(type.componentType()) + "[]";
    }
    return className(Types.internalName(type));
  }

  /** The source spelling of a generic type; arguments of an enclosing type are not repeated. */
  String name(final GenericType type) {
    return switch (type) {
      case GenericType.Primitive p -> p.type().displayName();
      case GenericType.TypeVariable v -> v.name();
      case GenericType.ArrayType a -> name(a.component()) + "[]";
      case GenericType.Wildcard w ->
          switch (w.kind()) {
            case UNBOUNDED -> "?";
            case EXTENDS -> "? extends " + name(w.bound());
            case SUPER -> "? super " + name(w.bound());
          };
      case GenericType.ClassType c -> {
        final String raw = name(c.raw());
        yield c.arguments().isEmpty()
            ? raw
            : raw
                + c.arguments().stream()
                    .map(this::name)
                    .collect(Collectors.joining(", ", "<", ">"));
      }
    };
  }

  /** {@code <T extends Comparable<T>, U>}, or the empty string without type parameters. */
  String typeParameters(final List<GenericType.TypeParameter> parameters) {
    if (parameters.isEmpty()) {
      return "";
    }
    return parameters.stream()
        .map(
            p -> {
              final List<GenericType> bounds =
                  p.bounds().stream().filter(b -> !isObject(b)).toList();
              return bounds.isEmpty()
                  ? p.name()
                  : p.name()
                      + " extends "
                      + bounds.stream().map(this::name).collect(Collectors.joining(" & "));
            })
        .collect(Collectors.joining(", ", "<", ">"));
  }

  private static boolean isObject(final GenericType t) {
    return t instanceof GenericType.ClassType c
        && c.arguments().isEmpty()
        && c.raw().descriptorString().equals("Ljava/lang/Object;");
  }

  String className(final String internalName) {
    final String parent = nestedParents.get(internalName);
    if (parent != null) {
      return className(parent) + "." + nestedNames.get(internalName);
    }
    final int dollar = heuristicDollar(internalName);
    if (dollar > 0) {
      return className(internalName.substring(0, dollar))
          + "."
          + internalName.substring(dollar + 1);
    }
    return topLevelName(internalName);
  }

  private static int heuristicDollar(final String internalName) {
    final int slash = internalName.lastIndexOf('/');
    final int dollar = internalName.lastIndexOf('$');
    if (dollar <= slash + 1 || dollar == internalName.length() - 1) {
      return -1;
    }
    final char next = internalName.charAt(dollar + 1);
    return Character.isJavaIdentifierStart(next) && !Character.isDigit(next) ? dollar : -1;
  }

  private String topLevelName(final String internalName) {
    final int slash = internalName.lastIndexOf('/');
    final String pkg = slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.');
    final String simple = internalName.substring(slash + 1);
    final String qualified = pkg.isEmpty() ? simple : pkg + "." + simple;
    if (nestedSimpleNames.contains(simple) && !pkg.isEmpty()) {
      // a member class of that name would shadow an import or a same-package type
      return qualified;
    }
    if (pkg.equals("java.lang") || pkg.equals(currentPackage)) {
      return claim(simple, qualified) ? simple : qualified;
    }
    if (pkg.isEmpty()) {
      return simple;
    }
    if (claim(simple, qualified)) {
      importsBySimpleName.put(simple, qualified);
      return simple;
    }
    return qualified;
  }

  private boolean claim(final String simple, final String qualified) {
    final String existing = claimed.putIfAbsent(simple, qualified);
    return existing == null || existing.equals(qualified);
  }
}
