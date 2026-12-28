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
  private final Map<Integer, Variable> lastBySlot = new HashMap<>();
  private final Map<String, Variable> fallbackBySlotAndType = new HashMap<>();
  private int tempCounter;

  private final Variable thisVariable;
  private final List<Variable> parameters = new ArrayList<>();

  LocalVariables(
      final ClassDesc owner,
      final boolean isStatic,
      final MethodTypeDesc descriptor,
      final List<LocalVariable> table,
      final Map<Label, Integer> labelIndex) {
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
      lastBySlot.put(0, thisVariable);
      slot = 1;
    }
    for (int i = 0; i < descriptor.parameterCount(); i++) {
      final ClassDesc type = descriptor.parameterType(i);
      final String declared = declaredParameterName(raw, slot);
      final Variable param =
          new Variable(unique(declared != null ? declared : "arg" + i), type, true);
      interned.put(param.name() + ":" + type.descriptorString(), param);
      parameters.add(param);
      lastBySlot.put(slot, param);
      scopes.add(new Scope(slot, 0, Integer.MAX_VALUE, param));
      slot += Types.isWide(type) ? 2 : 1;
    }
    for (final Scope scope : raw) {
      if (scope.start() == 0 && isParameterSlot(scope.slot(), isStatic, descriptor)) {
        continue;
      }
      scopes.add(new Scope(scope.slot(), scope.start(), scope.end(), intern(scope.variable())));
    }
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
    final Variable last = lastBySlot.get(slot);
    if (last != null && compatible(last.type(), kindType)) {
      return last;
    }
    return fallback(slot, kindType);
  }

  Variable store(final int slot, final int insnIndex, final ClassDesc valueType) {
    final Variable fromScope = find(slot, insnIndex + 1, insnIndex);
    if (fromScope != null) {
      lastBySlot.put(slot, fromScope);
      return fromScope;
    }
    final Variable last = lastBySlot.get(slot);
    final Variable chosen =
        last != null && compatible(last.type(), valueType) ? last : fallback(slot, valueType);
    lastBySlot.put(slot, chosen);
    return chosen;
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

  private Variable fallback(final int slot, final ClassDesc type) {
    final ClassDesc concrete = type.equals(Types.NULL_TYPE) ? Types.OBJECT : type;
    final ClassDesc normalized = Types.isIntLike(concrete) ? Types.INT : concrete;
    final String key = slot + ":" + normalized.descriptorString();
    return fallbackBySlotAndType.computeIfAbsent(
        key, k -> new Variable(unique("local" + slot), concrete, false));
  }

  private static boolean compatible(final ClassDesc varType, final ClassDesc valueType) {
    if (Types.isIntLike(varType) && Types.isIntLike(valueType)) {
      return true;
    }
    if (varType.isPrimitive() || valueType.isPrimitive()) {
      return varType.equals(valueType);
    }
    return true;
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
}
