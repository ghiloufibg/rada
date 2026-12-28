package dev.rada.cli;

import dev.rada.core.DecompilerOptions;
import dev.rada.core.RadaException;
import dev.rada.core.SourceLevel;
import dev.rada.ir.ClassIr;
import dev.rada.ir.ClassLifter;
import dev.rada.ir.Flags;
import dev.rada.ir.GenericType;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import dev.rada.printer.ClassUnit;
import dev.rada.printer.JavaPrinter;
import dev.rada.reader.ClassBytes;
import dev.rada.reader.ClassFiles;
import dev.rada.structure.Structurer;
import dev.rada.sugar.EnumSwitchRecovery;
import dev.rada.sugar.SugarPipeline;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Library entry point: class files in, Java sources out. */
public final class Decompiler {
  private static final Logger LOG = LoggerFactory.getLogger(Decompiler.class);

  private final DecompilerOptions options;

  public Decompiler(final DecompilerOptions options) {
    this.options = options;
  }

  /** Where each nested class lives and what it is called inside its outer class. */
  private record Nesting(
      Map<String, String> parents, Map<String, String> names, Set<String> sealedTypes) {}

  /** Returns relative source path to source text, for every top-level class in the input. */
  public Map<String, String> decompile(final List<ClassBytes> classes) {
    final Map<String, ClassIr> byInternalName = new LinkedHashMap<>();
    for (final ClassBytes bytes : classes) {
      try {
        final ClassIr ir = ClassLifter.lift(ClassFiles.parse(bytes), options.failFast());
        if (isNotAClass(ir)) {
          continue;
        }
        byInternalName.put(Types.internalName(ir.type()), ir);
      } catch (final RadaException e) {
        if (options.failFast()) {
          throw e;
        }
        LOG.warn("Skipping {}: {}", bytes.origin(), e.getMessage());
      }
    }

    final Nesting nesting = nesting(byInternalName);
    final Map<String, String> output = new LinkedHashMap<>();
    for (final Map.Entry<String, ClassIr> e : byInternalName.entrySet()) {
      if (nesting.parents().containsKey(e.getKey())) {
        continue;
      }
      final ClassUnit unit = unit(e.getKey(), e.getValue().flags(), false, byInternalName, nesting);
      final String source =
          JavaPrinter.print(unit, nesting.parents(), nesting.names(), options.includeHeader());
      output.put(e.getKey() + ".java", source);
    }
    return output;
  }

  /**
   * Member classes are named by their InnerClasses entry. Local and anonymous classes have no name
   * in the source, so they become members of the class they are compiled inside, named after their
   * binary name ({@code $1}, {@code $1Local}), which is a valid identifier.
   */
  private static Nesting nesting(final Map<String, ClassIr> classes) {
    final Map<String, String> parents = new HashMap<>();
    final Map<String, String> names = new HashMap<>();
    for (final ClassIr ir : classes.values()) {
      for (final ClassIr.InnerClassInfo info : ir.innerClasses()) {
        final String inner = Types.internalName(info.inner());
        if (info.outer() != null && info.simpleName() != null) {
          parents.put(inner, Types.internalName(info.outer()));
          names.put(inner, info.simpleName());
        } else if (classes.containsKey(inner)) {
          final int dollar = inner.lastIndexOf('$');
          final String enclosing = dollar > 0 ? inner.substring(0, dollar) : null;
          if (enclosing != null && classes.containsKey(enclosing)) {
            parents.put(inner, enclosing);
            names.put(inner, "$" + inner.substring(dollar + 1));
          }
        }
      }
    }
    final Set<String> sealed = new HashSet<>();
    for (final ClassIr ir : classes.values()) {
      if (ir.isSealed() && !ir.isEnum()) {
        sealed.add(Types.internalName(ir.type()));
      }
    }
    return new Nesting(parents, names, sealed);
  }

  private ClassUnit unit(
      final String internalName,
      final int flags,
      final boolean constantBody,
      final Map<String, ClassIr> all,
      final Nesting nesting) {
    final ClassIr ir = all.get(internalName);
    final boolean nested = nesting.parents().containsKey(internalName);

    List<ClassUnit.MethodSource> methods = new ArrayList<>();
    for (final ClassIr.MethodIr m : ir.methods()) {
      methods.add(
          ConstructorFixes.apply(
              methodSource(
                  ir, m, enumConstants(all), switchMapTable(all), new OverloadCasts(all))));
    }
    methods = LambdaInlining.apply(ir, methods);
    methods =
        methods.stream()
            .map(
                m -> m.body() == null ? m : m.withBody(dev.rada.types.TempInlining.apply(m.body())))
            .toList();

    List<ClassUnit.EnumConstant> constants = null;
    final Set<String> consumed = new HashSet<>();
    if (ir.isEnum() && !constantBody) {
      final EnumRecovery.Result recovered =
          EnumRecovery.recover(
              ir, methods, body -> unit(body, all.get(body).flags(), true, all, nesting));
      constants = recovered.constants();
      methods = recovered.methods();
      consumed.addAll(recovered.bodyClasses());
    } else if (ir.isRecord()) {
      methods = RecordRecovery.recover(ir, methods);
    }
    if (constantBody) {
      methods =
          methods.stream()
              .map(
                  m ->
                      m.body() == null
                          ? m
                          : m.withBody(
                              OwnerNormalization.apply(m.body(), ir.type(), ir.superclass())))
              .toList();
    }
    final FieldInitializers.Result initializers = FieldInitializers.recover(ir, methods);
    methods = initializers.methods();

    final List<ClassUnit> children = new ArrayList<>();
    for (final ClassIr.InnerClassInfo info : ir.innerClasses()) {
      final String child = Types.internalName(info.inner());
      if (internalName.equals(nesting.parents().get(child))
          && all.containsKey(child)
          && !consumed.contains(child)
          && !isSwitchMapHolder(all.get(child))) {
        final int childFlags = info.outer() != null ? info.flags() : all.get(child).flags();
        children.add(unit(child, childFlags, false, all, nesting));
      }
    }
    final String simple =
        nesting
            .names()
            .getOrDefault(internalName, internalName.substring(internalName.lastIndexOf('/') + 1));
    final boolean forceStatic =
        nested
            && !ir.isInterface()
            && !ir.isEnum()
            && !ir.isRecord()
            && !Flags.has(flags, Flags.STATIC);
    return new ClassUnit(
        ir,
        simple,
        flags,
        methods,
        children,
        constants,
        forceStatic,
        isNonSealed(ir, flags, nesting),
        initializers.initializers());
  }

  /** Locals come from the LocalVariableTypeTable, parameters from the method's Signature. */
  private static Map<Variable, GenericType> genericTypes(
      final ClassIr owner, final ClassIr.MethodIr m) {
    final Map<Variable, GenericType> generics = new HashMap<>(m.body().genericTypes());
    final var signature = m.signature();
    if (signature == null) {
      return generics;
    }
    final var parameters = m.body().parameters();
    int offset = 0;
    if (signature.parameters().size() != parameters.size() && m.name().equals("<init>")) {
      offset =
          owner.isEnum()
              ? 2
              : owner.fields().stream().anyMatch(f -> f.name().startsWith("this$")) ? 1 : 0;
    }
    for (int i = 0; i < parameters.size(); i++) {
      final int index = i - offset;
      if (index >= 0 && index < signature.parameters().size()) {
        generics.putIfAbsent(parameters.get(i), signature.parameters().get(index));
      }
    }
    return generics;
  }

  private ClassUnit.MethodSource methodSource(
      final ClassIr owner,
      final ClassIr.MethodIr m,
      final java.util.function.Function<java.lang.constant.ClassDesc, List<String>> enums,
      final java.util.function.BiFunction<
              java.lang.constant.ClassDesc, String, Map<Integer, String>>
          switchMaps,
      final OverloadCasts overloads) {
    if (m.failure() != null) {
      return new ClassUnit.MethodSource(m, List.of(), null, m.failure());
    }
    if (m.body() == null) {
      return new ClassUnit.MethodSource(m, List.of(), null, null);
    }
    final List<String> parameterNames = m.body().parameters().stream().map(p -> p.name()).toList();
    try {
      final var generics = genericTypes(owner, m);
      final SourceLevel level = new SourceLevel(owner.majorVersion());
      final List<Stmt> statements =
          GenericCasts.apply(
              owner,
              m,
              generics,
              EnumSwitchRecovery.apply(
                  SugarPipeline.apply(Structurer.structure(m.body(), level), m.body(), level),
                  enums,
                  switchMaps));
      return new ClassUnit.MethodSource(
          m, parameterNames, overloads.apply(statements), null, 0, false, generics);
    } catch (final RuntimeException e) {
      if (options.failFast()) {
        throw e;
      }
      LOG.warn("Method {}.{} failed: {}", owner.type().displayName(), m.name(), e.toString());
      return new ClassUnit.MethodSource(
          m, parameterNames, null, e.getClass().getSimpleName() + ": " + e.getMessage());
    }
  }

  /** A permitted subclass must say what it does about sealing: final, sealed or non-sealed. */
  private static boolean isNonSealed(final ClassIr ir, final int flags, final Nesting nesting) {
    if (ir.isSealed() || ir.isEnum() || ir.isRecord() || Flags.has(flags, Flags.FINAL)) {
      return false;
    }
    final boolean extendsSealed =
        (ir.superclass() != null
                && nesting.sealedTypes().contains(Types.internalName(ir.superclass())))
            || ir.interfaces().stream()
                .anyMatch(i -> nesting.sealedTypes().contains(Types.internalName(i)));
    return extendsSealed;
  }

  /** The constant names of each enum in the input, in declaration order, which is ordinal order. */
  private static java.util.function.Function<java.lang.constant.ClassDesc, List<String>>
      enumConstants(final Map<String, ClassIr> all) {
    return type -> {
      final ClassIr enumeration = all.get(Types.internalName(type));
      return enumeration == null || !enumeration.isEnum()
          ? null
          : enumeration.fields().stream()
              .filter(f -> Flags.has(f.flags(), Flags.ENUM))
              .map(f -> f.name())
              .toList();
    };
  }

  /** package-info and module-info are class files, but they hold annotations, not a class. */
  private static boolean isNotAClass(final ClassIr ir) {
    final String name = ir.type().displayName();
    return name.equals("package-info") || name.equals("module-info");
  }

  /**
   * javac switches on an enum from another class through a helper class holding {@code
   * $SwitchMap$...} arrays. Its static initialiser says which number belongs to which constant.
   */
  private static java.util.function.BiFunction<
          java.lang.constant.ClassDesc, String, Map<Integer, String>>
      switchMapTable(final Map<String, ClassIr> all) {
    return (owner, field) -> {
      final ClassIr helper = all.get(Types.internalName(owner));
      if (helper == null) {
        return null;
      }
      final Map<Integer, String> numbers = new java.util.TreeMap<>();
      for (final ClassIr.MethodIr m : helper.methods()) {
        if (!m.name().equals("<clinit>") || m.body() == null) {
          continue;
        }
        for (final var block : m.body().cfg().blocks()) {
          for (final Stmt s : block.statements()) {
            if (s instanceof Stmt.Assign a
                && a.target() instanceof dev.rada.ir.Expr.ArrayGet get
                && get.array() instanceof dev.rada.ir.Expr.FieldGet table
                && table.name().equals(field)
                && get.index() instanceof dev.rada.ir.Expr.Call ordinal
                && ordinal.target() instanceof dev.rada.ir.Expr.FieldGet constant
                && a.value() instanceof dev.rada.ir.Expr.Literal number
                && number.value() instanceof Integer k) {
              numbers.put(k, constant.name());
            }
          }
        }
      }
      return numbers;
    };
  }

  /** The synthetic class javac makes to hold {@code $SwitchMap$} arrays; nothing to show for it. */
  private static boolean isSwitchMapHolder(final ClassIr ir) {
    return Flags.has(ir.flags(), Flags.SYNTHETIC)
        && !ir.fields().isEmpty()
        && ir.fields().stream().allMatch(f -> f.name().startsWith("$SwitchMap$"));
  }
}
