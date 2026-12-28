package dev.rada.ir;

import java.lang.classfile.Label;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolves JVM local slots to source variables, using the LocalVariableTable when present. */
final class LocalVariables {
  private record Scope(int slot, int start, int end, Variable variable) {}

  private final List<Scope> scopes = new ArrayList<>();
  private final Map<String, Variable> interned = new HashMap<>();
  private final Set<String> usedNames = new HashSet<>();
  private final Map<Integer, Variable> webVariables = new HashMap<>();
  private final int[] webOfInsn;
  private final Map<Variable, GenericType> genericTypes = new HashMap<>();
  private int tempCounter;

  private final Variable thisVariable;
  private final List<Variable> parameters = new ArrayList<>();

  LocalVariables(
      final ClassDesc owner,
      final boolean isStatic,
      final MethodTypeDesc descriptor,
      final List<LocalVariable> table,
      final List<java.lang.classfile.instruction.LocalVariableType> typeTable,
      final Map<Label, Integer> labelIndex,
      final LocalWebs.Result webs) {
    this.webOfInsn = webs.webOfInsn();
    usedNames.add("this");
    final List<Scope> raw = new ArrayList<>();
    for (final LocalVariable lv : table) {
      raw.add(
          new Scope(
              lv.slot(),
              labelIndex.get(lv.startScope()),
              labelIndex.get(lv.endScope()),
              new Variable(lv.name().stringValue(), lv.typeSymbol(), false)));
    }
    int slot = 0;
    if (isStatic) {
      thisVariable = null;
    } else {
      thisVariable = new Variable("this", owner, true);
      webVariables.put(webs.parameterWebs().get(0), thisVariable);
      slot = 1;
    }
    for (int i = 0; i < descriptor.parameterCount(); i++) {
      final ClassDesc type = descriptor.parameterType(i);
      final String declared = declaredParameterName(raw, slot);
      final Variable param =
          new Variable(unique(declared != null ? declared : "arg" + i), type, true);
      interned.put(param.name() + ":" + type.descriptorString(), param);
      parameters.add(param);
      webVariables.put(webs.parameterWebs().get(slot), param);
      scopes.add(new Scope(slot, 0, Integer.MAX_VALUE, param));
      slot += Types.isWide(type) ? 2 : 1;
    }
    for (final Scope scope : raw) {
      if (scope.start() == 0 && isParameterSlot(scope.slot(), isStatic, descriptor)) {
        continue;
      }
      scopes.add(new Scope(scope.slot(), scope.start(), scope.end(), intern(scope.variable())));
    }
    recordGenericTypes(typeTable, labelIndex);
  }

  Variable thisVariable() {
    return thisVariable;
  }

  List<Variable> parameters() {
    return List.copyOf(parameters);
  }

  Variable load(final int slot, final int insnIndex, final ClassDesc kindType) {
    final Variable fromScope = find(slot, insnIndex, insnIndex);
    if (fromScope != null) {
      return fromScope;
    }
    return webVariable(slot, insnIndex, kindType);
  }

  Variable store(final int slot, final int insnIndex, final ClassDesc valueType) {
    final Variable fromScope = find(slot, insnIndex + 1, insnIndex);
    if (fromScope != null) {
      return fromScope;
    }
    return webVariable(slot, insnIndex, valueType);
  }

  /** Variable for the web of reads and writes this instruction belongs to. */
  private Variable webVariable(final int slot, final int insnIndex, final ClassDesc type) {
    final ClassDesc concrete = type.equals(Types.NULL_TYPE) ? Types.OBJECT : type;
    final ClassDesc normalized = Types.isIntLike(concrete) ? Types.INT : concrete;
    return webVariables.computeIfAbsent(
        webOfInsn[insnIndex], web -> new Variable(unique("local" + slot), normalized, false));
  }

  Variable temp(final ClassDesc type) {
    String name;
    do {
      name = "tmp" + (++tempCounter);
    } while (!usedNames.add(name));
    return new Variable(name, type, false);
  }

  Variable named(final String base, final ClassDesc type) {
    return new Variable(unique(base), type, false);
  }

  private Variable find(final int slot, final int startAtMost, final int insnIndex) {
    Scope best = null;
    for (final Scope s : scopes) {
      if (s.slot() == slot && s.start() <= startAtMost && insnIndex < s.end()) {
        if (best == null || s.start() >= best.start()) {
          best = s;
        }
      }
    }
    return best == null ? null : best.variable();
  }

  private Variable intern(final Variable v) {
    final String key = v.name() + ":" + v.type().descriptorString();
    final Variable existing = interned.get(key);
    if (existing != null) {
      return existing;
    }
    final Variable created = new Variable(unique(v.name()), v.type(), false);
    interned.put(key, created);
    return created;
  }

  private String unique(final String base) {
    if (usedNames.add(base)) {
      return base;
    }
    int n = 2;
    while (!usedNames.add(base + n)) {
      n++;
    }
    return base + n;
  }

  private static String declaredParameterName(final List<Scope> raw, final int slot) {
    for (final Scope s : raw) {
      if (s.slot() == slot && s.start() == 0) {
        return s.variable().name();
      }
    }
    return null;
  }

  private static boolean isParameterSlot(
      final int slot, final boolean isStatic, final MethodTypeDesc descriptor) {
    int s = isStatic ? 0 : 1;
    if (!isStatic && slot == 0) {
      return true;
    }
    for (int i = 0; i < descriptor.parameterCount(); i++) {
      if (s == slot) {
        return true;
      }
      s += Types.isWide(descriptor.parameterType(i)) ? 2 : 1;
    }
    return false;
  }

  Map<Variable, GenericType> genericTypes() {
    return Map.copyOf(genericTypes);
  }

  private void recordGenericTypes(
      final List<java.lang.classfile.instruction.LocalVariableType> typeTable,
      final Map<Label, Integer> labelIndex) {
    for (final var entry : typeTable) {
      final int start = labelIndex.get(entry.startScope());
      for (final Scope s : scopes) {
        if (s.slot() == entry.slot()
            && s.start() == start
            && s.variable().name().startsWith(entry.name().stringValue())) {
          try {
            genericTypes.put(s.variable(), Signatures.parseField(entry.signature().stringValue()));
          } catch (final RuntimeException e) {
            // an unparseable signature just leaves the variable with its erased type
          }
        }
      }
    }
  }

  /**
   * javac records a variable's scope only where it is definitely assigned, so some of its writes
   * and reads have no table entry. They still belong to the same variable: everything connected to
   * a named access through reaching definitions shares its name.
   */
  void bind(final int slot, final int insnIndex, final boolean store) {
    final Variable named =
        store ? find(slot, insnIndex + 1, insnIndex) : find(slot, insnIndex, insnIndex);
    if (named != null && webOfInsn[insnIndex] >= 0) {
      webVariables.putIfAbsent(webOfInsn[insnIndex], named);
    }
  }
}
