package dev.rada.cli;

import dev.rada.core.DecompilerOptions;
import dev.rada.core.RadaException;
import dev.rada.ir.ClassIr;
import dev.rada.ir.ClassLifter;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import dev.rada.printer.ClassUnit;
import dev.rada.printer.JavaPrinter;
import dev.rada.reader.ClassBytes;
import dev.rada.reader.ClassFiles;
import dev.rada.structure.Structurer;
import dev.rada.types.DeclarationPlacement;
import dev.rada.types.TempInlining;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Library entry point: class files in, Java sources out. */
public final class Decompiler {
  private static final Logger LOG = LoggerFactory.getLogger(Decompiler.class);

  private final DecompilerOptions options;

  public Decompiler(final DecompilerOptions options) {
    this.options = options;
  }

  /** Returns relative source path to source text, for every top-level class in the input. */
  public Map<String, String> decompile(final List<ClassBytes> classes) {
    final Map<String, ClassIr> byInternalName = new LinkedHashMap<>();
    final Map<String, String> failures = new LinkedHashMap<>();
    for (final ClassBytes bytes : classes) {
      try {
        final ClassIr ir = ClassLifter.lift(ClassFiles.parse(bytes), options.failFast());
        byInternalName.put(Types.internalName(ir.type()), ir);
      } catch (final RadaException e) {
        if (options.failFast()) {
          throw e;
        }
        LOG.warn("Skipping {}: {}", bytes.origin(), e.getMessage());
        failures.put(bytes.origin(), e.getMessage());
      }
    }

    final Map<String, String> nestedParents = new HashMap<>();
    final Map<String, String> nestedNames = new HashMap<>();
    for (final ClassIr ir : byInternalName.values()) {
      for (final ClassIr.InnerClassInfo info : ir.innerClasses()) {
        if (info.outer() != null && info.simpleName() != null) {
          nestedParents.put(Types.internalName(info.inner()), Types.internalName(info.outer()));
          nestedNames.put(Types.internalName(info.inner()), info.simpleName());
        }
      }
    }

    final Map<String, String> output = new LinkedHashMap<>();
    for (final Map.Entry<String, ClassIr> e : byInternalName.entrySet()) {
      if (nestedParents.containsKey(e.getKey())) {
        continue;
      }
      final ClassUnit unit =
          unit(e.getKey(), e.getValue().flags(), byInternalName, nestedParents, nestedNames);
      final String source =
          JavaPrinter.print(unit, nestedParents, nestedNames, options.includeHeader());
      output.put(e.getKey() + ".java", source);
    }
    return output;
  }

  private ClassUnit unit(
      final String internalName,
      final int flags,
      final Map<String, ClassIr> all,
      final Map<String, String> nestedParents,
      final Map<String, String> nestedNames) {
    final ClassIr ir = all.get(internalName);
    final List<ClassUnit> nested = new ArrayList<>();
    for (final ClassIr.InnerClassInfo info : ir.innerClasses()) {
      final String child = Types.internalName(info.inner());
      if (internalName.equals(nestedParents.get(child)) && all.containsKey(child)) {
        nested.add(unit(child, info.flags(), all, nestedParents, nestedNames));
      }
    }
    final List<ClassUnit.MethodSource> methods = new ArrayList<>();
    for (final ClassIr.MethodIr m : ir.methods()) {
      methods.add(methodSource(ir, m));
    }
    final String simple =
        nestedNames.getOrDefault(
            internalName, internalName.substring(internalName.lastIndexOf('/') + 1));
    return new ClassUnit(ir, simple, flags, methods, nested);
  }

  private ClassUnit.MethodSource methodSource(final ClassIr owner, final ClassIr.MethodIr m) {
    if (m.failure() != null) {
      return new ClassUnit.MethodSource(m, List.of(), null, m.failure());
    }
    if (m.body() == null) {
      return new ClassUnit.MethodSource(m, List.of(), null, null);
    }
    final List<String> parameterNames = m.body().parameters().stream().map(p -> p.name()).toList();
    try {
      List<Stmt> statements = Structurer.structure(m.body());
      statements = TempInlining.apply(statements);
      final var declared = new ArrayList<>(m.body().parameters());
      if (m.body().thisVariable() != null) {
        declared.add(m.body().thisVariable());
      }
      statements = DeclarationPlacement.apply(statements, declared);
      return new ClassUnit.MethodSource(m, parameterNames, statements, null);
    } catch (final RuntimeException e) {
      if (options.failFast()) {
        throw e;
      }
      LOG.warn("Method {}.{} failed: {}", owner.type().displayName(), m.name(), e.toString());
      return new ClassUnit.MethodSource(
          m, parameterNames, null, e.getClass().getSimpleName() + ": " + e.getMessage());
    }
  }
}
