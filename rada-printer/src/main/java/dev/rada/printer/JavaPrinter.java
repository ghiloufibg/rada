package dev.rada.printer;

import dev.rada.core.RadaVersion;
import dev.rada.ir.ClassIr;
import dev.rada.ir.Flags;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Prints a top-level class, with its member classes nested inside, as Java source. */
public final class JavaPrinter {
  private static final String INDENT = "    ";

  private final TypeNamer names;
  private final ExprPrinter exprPrinter;

  private JavaPrinter(final TypeNamer names) {
    this.names = names;
    this.exprPrinter = new ExprPrinter(names);
  }

  /**
   * @param nestedParents internal name of a member class to the internal name of its outer class
   * @param nestedNames internal name of a member class to its simple name
   */
  public static String print(
      final ClassUnit unit,
      final Map<String, String> nestedParents,
      final Map<String, String> nestedNames,
      final boolean includeHeader) {
    final String internal = Types.internalName(unit.ir().type());
    final int slash = internal.lastIndexOf('/');
    final String pkg = slash < 0 ? "" : internal.substring(0, slash).replace('/', '.');
    final TypeNamer namer = new TypeNamer(pkg, nestedParents, nestedNames);
    final JavaPrinter printer = new JavaPrinter(namer);
    final StringBuilder body = new StringBuilder();
    printer.classDeclaration(unit, body, 0);

    final StringBuilder file = new StringBuilder();
    if (includeHeader) {
      file.append("// Decompiled by Rada ").append(RadaVersion.VALUE).append('\n');
      file.append("// class file version ").append(unit.ir().majorVersion()).append("\n\n");
    }
    if (!pkg.isEmpty()) {
      file.append("package ").append(pkg).append(";\n\n");
    }
    if (!namer.imports().isEmpty()) {
      namer.imports().values().forEach(i -> file.append("import ").append(i).append(";\n"));
      file.append('\n');
    }
    return file.append(body).toString();
  }

  private void classDeclaration(final ClassUnit unit, final StringBuilder out, final int depth) {
    final ClassIr ir = unit.ir();
    final String indent = INDENT.repeat(depth);
    final boolean isInterface = ir.isInterface();
    final boolean isEnum = unit.enumConstants() != null;
    final boolean isRecord = ir.isRecord();
    final StringBuilder head =
        new StringBuilder(annotationLines(ir.annotations(), indent)).append(indent);
    head.append(classModifiers(unit, isInterface, isEnum, isRecord, depth > 0));
    head.append(
        Flags.has(ir.flags(), Flags.ANNOTATION)
            ? "@interface "
            : isInterface ? "interface " : isEnum ? "enum " : isRecord ? "record " : "class ");
    final var signature = ir.signature();
    head.append(unit.simpleName());
    if (signature != null) {
      head.append(names.typeParameters(signature.typeParameters()));
    }
    if (isRecord) {
      head.append(
          ir.recordComponents().stream()
              .map(
                  c ->
                      (c.signature() != null ? names.name(c.signature()) : names.name(c.type()))
                          + " "
                          + c.name())
              .collect(Collectors.joining(", ", "(", ")")));
    }
    final boolean isAnnotation = Flags.has(ir.flags(), Flags.ANNOTATION);
    final List<String> interfaces =
        isAnnotation
            ? List.of()
            : signature != null && signature.interfaces().size() == ir.interfaces().size()
                ? signature.interfaces().stream().map(names::name).toList()
                : ir.interfaces().stream().map(names::name).toList();
    if (!isInterface
        && !isEnum
        && !isRecord
        && ir.superclass() != null
        && !ir.superclass().equals(Types.OBJECT)) {
      head.append(" extends ")
          .append(
              signature != null && signature.superclass() != null
                  ? names.name(signature.superclass())
                  : names.name(ir.superclass()));
    }
    if (!interfaces.isEmpty()) {
      head.append(isInterface ? " extends " : " implements ").append(String.join(", ", interfaces));
    }
    if (ir.isSealed() && !isEnum) {
      head.append(" permits ")
          .append(
              ir.permittedSubclasses().stream().map(names::name).collect(Collectors.joining(", ")));
    }
    out.append(head).append(" {\n");

    final List<String> members = new ArrayList<>();
    if (isEnum) {
      members.add(enumConstants(unit, depth + 1));
    }
    for (final ClassIr.FieldIr field : ir.fields()) {
      if (isPrintedField(field, isEnum, isRecord)) {
        members.add(field(field, isInterface, depth + 1, unit.initializers().get(field.name())));
      }
    }
    for (final ClassUnit.MethodSource method : unit.methods()) {
      final String text = method(unit, method, depth + 1);
      if (text != null) {
        members.add(text);
      }
    }
    for (final ClassUnit nested : unit.nested()) {
      final StringBuilder sb = new StringBuilder();
      classDeclaration(nested, sb, depth + 1);
      members.add(sb.toString());
    }
    out.append(String.join("\n", members));
    out.append(indent).append("}\n");
  }

  /** One annotation per line, each indented, ready to put in front of a declaration. */
  private String annotationLines(
      final List<dev.rada.ir.AnnotationIr> annotations, final String indent) {
    final StringBuilder sb = new StringBuilder();
    for (final dev.rada.ir.AnnotationIr a : annotations) {
      sb.append(indent).append(annotation(a)).append('\n');
    }
    return sb.toString();
  }

  private String annotation(final dev.rada.ir.AnnotationIr a) {
    final StringBuilder sb = new StringBuilder("@").append(names.name(a.type()));
    if (a.elements().isEmpty()) {
      return sb.toString();
    }
    if (a.elements().size() == 1 && a.elements().get(0).name().equals("value")) {
      return sb.append('(')
          .append(annotationValue(a.elements().get(0).value()))
          .append(')')
          .toString();
    }
    return sb.append(
            a.elements().stream()
                .map(e -> e.name() + " = " + annotationValue(e.value()))
                .collect(Collectors.joining(", ", "(", ")")))
        .toString();
  }

  private String annotationValue(final dev.rada.ir.AnnotationIr.Value value) {
    return switch (value) {
      case dev.rada.ir.AnnotationIr.Value.Constant c -> exprPrinter.print(c.literal());
      case dev.rada.ir.AnnotationIr.Value.EnumConstant e -> names.name(e.type()) + "." + e.name();
      case dev.rada.ir.AnnotationIr.Value.ClassLiteral c -> names.name(c.type()) + ".class";
      case dev.rada.ir.AnnotationIr.Value.Nested n -> annotation(n.annotation());
      case dev.rada.ir.AnnotationIr.Value.Array a ->
          a.values().stream()
              .map(this::annotationValue)
              .collect(Collectors.joining(", ", "{", "}"));
    };
  }

  /** The members of a class body, as used for an enum constant that has its own body. */
  private String constantBody(final ClassUnit unit, final int depth) {
    final List<String> members = new ArrayList<>();
    for (final ClassIr.FieldIr field : unit.ir().fields()) {
      if (isPrintedField(field, false, false)) {
        members.add(field(field, false, depth + 1, null));
      }
    }
    for (final ClassUnit.MethodSource method : unit.methods()) {
      if (method.method().name().equals("<init>")) {
        continue;
      }
      final String text = method(unit, method, depth + 1);
      if (text != null) {
        members.add(text);
      }
    }
    return String.join("\n", members);
  }

  private String enumConstants(final ClassUnit unit, final int depth) {
    final String indent = INDENT.repeat(depth);
    final StringBuilder sb = new StringBuilder();
    final var constants = unit.enumConstants();
    for (int i = 0; i < constants.size(); i++) {
      final ClassUnit.EnumConstant c = constants.get(i);
      sb.append(indent).append(c.name());
      if (!c.arguments().isEmpty()) {
        sb.append(
            c.arguments().stream()
                .map(exprPrinter::print)
                .collect(Collectors.joining(", ", "(", ")")));
      }
      if (c.body() != null) {
        sb.append(" {\n").append(constantBody(c.body(), depth)).append(indent).append("}");
      }
      sb.append(i + 1 < constants.size() ? ",\n" : ";\n");
    }
    if (constants.isEmpty()) {
      sb.append(indent).append(";\n");
    }
    return sb.toString();
  }

  /**
   * Compiler-generated members are left out, except the this$0 and val$x fields that an inner class
   * needs to keep an outer instance and captured values; those are real, printable state.
   */
  private static boolean isPrintedField(
      final ClassIr.FieldIr f, final boolean isEnum, final boolean isRecord) {
    if (isEnum && Flags.has(f.flags(), Flags.ENUM)) {
      return false;
    }
    if (isRecord && !Flags.has(f.flags(), Flags.STATIC)) {
      return false;
    }
    if (Flags.has(f.flags(), Flags.SYNTHETIC)) {
      return f.name().startsWith("this$") || f.name().startsWith("val$");
    }
    return true;
  }

  private static String classModifiers(
      final ClassUnit unit,
      final boolean isInterface,
      final boolean isEnum,
      final boolean isRecord,
      final boolean nested) {
    final int flags = unit.flags();
    final StringBuilder sb = new StringBuilder();
    if (Flags.has(flags, Flags.PUBLIC)) {
      sb.append("public ");
    }
    if (nested && Flags.has(flags, Flags.PROTECTED)) {
      sb.append("protected ");
    }
    if (nested && Flags.has(flags, Flags.PRIVATE)) {
      sb.append("private ");
    }
    if (Flags.has(flags, Flags.ABSTRACT) && !isInterface && !isEnum) {
      sb.append("abstract ");
    }
    final boolean implicitlyStatic = isInterface || isEnum || isRecord;
    if (nested && !implicitlyStatic && (Flags.has(flags, Flags.STATIC) || unit.forceStatic())) {
      sb.append("static ");
    }
    if (unit.ir().isSealed() && !isEnum) {
      sb.append("sealed ");
    } else if (unit.nonSealed()) {
      sb.append("non-sealed ");
    }
    if (Flags.has(flags, Flags.FINAL) && !isEnum && !isRecord) {
      sb.append("final ");
    }
    return sb.toString();
  }

  private String field(
      final ClassIr.FieldIr f,
      final boolean inInterface,
      final int depth,
      final dev.rada.ir.Expr initializer) {
    final StringBuilder sb =
        new StringBuilder(annotationLines(f.annotations(), INDENT.repeat(depth)))
            .append(INDENT.repeat(depth));
    if (!inInterface) {
      sb.append(visibility(f.flags()));
      if (Flags.has(f.flags(), Flags.STATIC)) {
        sb.append("static ");
      }
      if (Flags.has(f.flags(), Flags.FINAL)) {
        sb.append("final ");
      }
      if (Flags.has(f.flags(), Flags.VOLATILE)) {
        sb.append("volatile ");
      }
      if (Flags.has(f.flags(), Flags.TRANSIENT)) {
        sb.append("transient ");
      }
    }
    sb.append(f.signature() != null ? names.name(f.signature()) : names.name(f.type()))
        .append(' ')
        .append(f.name());
    if (f.constant() != null) {
      sb.append(" = ").append(constant(f));
    } else if (initializer != null) {
      exprPrinter.useGenerics(java.util.Map.of());
      sb.append(" = ").append(exprPrinter.print(initializer));
    }
    return sb.append(";\n").toString();
  }

  private String constant(final ClassIr.FieldIr f) {
    final Object v = f.constant();
    final dev.rada.ir.Expr.Literal literal =
        switch (v) {
          case Integer i -> new dev.rada.ir.Expr.Literal(i, Types.INT);
          case Long l -> new dev.rada.ir.Expr.Literal(l, Types.LONG);
          case Float x -> new dev.rada.ir.Expr.Literal(x, Types.FLOAT);
          case Double d -> new dev.rada.ir.Expr.Literal(d, Types.DOUBLE);
          default -> new dev.rada.ir.Expr.Literal(v, Types.STRING);
        };
    return exprPrinter.print(dev.rada.ir.Exprs.coerce(literal, f.type(), false));
  }

  private static String visibility(final int flags) {
    if (Flags.has(flags, Flags.PUBLIC)) {
      return "public ";
    }
    if (Flags.has(flags, Flags.PROTECTED)) {
      return "protected ";
    }
    if (Flags.has(flags, Flags.PRIVATE)) {
      return "private ";
    }
    return "";
  }

  private String method(
      final ClassUnit unit, final ClassUnit.MethodSource source, final int depth) {
    final ClassIr.MethodIr m = source.method();
    final int flags = m.flags();
    final boolean accessor = m.name().startsWith("access$");
    if (!accessor && (Flags.has(flags, Flags.SYNTHETIC) || Flags.has(flags, Flags.BRIDGE))) {
      return null;
    }
    final boolean isConstructor = m.name().equals("<init>");
    final boolean isStaticInit = m.name().equals("<clinit>");
    final List<Stmt> body = trimmed(source.body());
    if (isConstructor && isImplicitDefaultConstructor(unit, source, body)) {
      return null;
    }
    final String indent = INDENT.repeat(depth);
    final StringBuilder sb = new StringBuilder(annotationLines(m.annotations(), indent));
    if (isStaticInit) {
      if (source.failure() == null && (body == null || body.isEmpty())) {
        return null;
      }
      sb.append(indent).append("static");
    } else {
      final boolean enumConstructor = isConstructor && unit.enumConstants() != null;
      sb.append(indent)
          .append(
              enumConstructor
                  ? ""
                  : methodModifiers(
                      unit.ir(), flags, source.body() == null && source.failure() == null));
      final var methodSignature = m.signature();
      if (methodSignature != null && !methodSignature.typeParameters().isEmpty()) {
        sb.append(names.typeParameters(methodSignature.typeParameters())).append(' ');
      }
      if (isConstructor) {
        sb.append(unit.simpleName());
      } else {
        sb.append(
                methodSignature != null
                    ? names.name(methodSignature.returnType())
                    : names.name(m.descriptor().returnType()))
            .append(' ')
            .append(m.name());
      }
      if (!source.compact()) {
        sb.append('(').append(parameters(unit.ir(), m, source)).append(')');
      }
      final boolean genericThrows =
          methodSignature != null
              && !methodSignature.thrown().isEmpty()
              && methodSignature.thrown().size() == m.exceptions().size();
      if (!m.exceptions().isEmpty()) {
        sb.append(" throws ")
            .append(
                genericThrows
                    ? methodSignature.thrown().stream()
                        .map(names::name)
                        .collect(Collectors.joining(", "))
                    : m.exceptions().stream().map(names::name).collect(Collectors.joining(", ")));
      }
    }
    if (m.annotationDefault() != null) {
      sb.append(" default ").append(annotationValue(m.annotationDefault()));
    }
    if (source.body() == null && source.failure() == null) {
      return sb.append(";\n").toString();
    }
    sb.append(" {\n");
    if (source.failure() != null) {
      sb.append(indent)
          .append(INDENT)
          .append("// Rada: could not decompile this method: ")
          .append(source.failure().replace('\n', ' '))
          .append('\n');
      sb.append(indent)
          .append(INDENT)
          .append("throw new UnsupportedOperationException(\"decompilation failed\");\n");
    } else {
      final List<Stmt> printable =
          isConstructor
              ? withoutImplicitSuper(body)
              : isStaticInit ? unqualifiedStaticTargets(body, unit.ir().type()) : body;
      final StringBuilder bodyText = new StringBuilder();
      exprPrinter.useGenerics(source.genericTypes());
      try {
        new StmtPrinter(exprPrinter, names, bodyText).block(printable, depth + 1);
        sb.append(bodyText);
      } catch (final RuntimeException e) {
        sb.append(indent)
            .append(INDENT)
            .append("// Rada: could not print this method: ")
            .append(String.valueOf(e.getMessage()).replace('\n', ' '))
            .append('\n');
        sb.append(indent)
            .append(INDENT)
            .append("throw new UnsupportedOperationException(\"decompilation failed\");\n");
      }
    }
    sb.append(indent).append("}\n");
    return sb.toString();
  }

  private String methodModifiers(final ClassIr owner, final int flags, final boolean noBody) {
    final StringBuilder sb = new StringBuilder();
    final boolean inInterface = owner.isInterface();
    if (!inInterface) {
      sb.append(visibility(flags));
    } else if (Flags.has(flags, Flags.PRIVATE)) {
      sb.append("private ");
    }
    if (Flags.has(flags, Flags.ABSTRACT) && !inInterface) {
      sb.append("abstract ");
    }
    if (Flags.has(flags, Flags.STATIC)) {
      sb.append("static ");
    }
    if (Flags.has(flags, Flags.FINAL)) {
      sb.append("final ");
    }
    if (Flags.has(flags, Flags.SYNCHRONIZED)) {
      sb.append("synchronized ");
    }
    if (Flags.has(flags, Flags.NATIVE)) {
      sb.append("native ");
    }
    if (inInterface
        && !noBody
        && !Flags.has(flags, Flags.STATIC)
        && !Flags.has(flags, Flags.PRIVATE)) {
      sb.append("default ");
    }
    return sb.toString();
  }

  private String parameters(
      final ClassIr owner, final ClassIr.MethodIr m, final ClassUnit.MethodSource source) {
    final var descriptor = m.descriptor();
    final var signature = m.signature();
    final int offset = signatureOffset(owner, m, source);
    final List<String> parts = new ArrayList<>();
    for (int i = source.hiddenParameters(); i < descriptor.parameterCount(); i++) {
      final String name =
          i < source.parameterNames().size() ? source.parameterNames().get(i) : "arg" + i;
      final int generic = i - offset;
      String type =
          signature != null && generic >= 0 && generic < signature.parameters().size()
              ? names.name(signature.parameters().get(generic))
              : names.name(descriptor.parameterType(i));
      if (Flags.has(m.flags(), Flags.VARARGS)
          && i == descriptor.parameterCount() - 1
          && type.endsWith("[]")) {
        type = type.substring(0, type.length() - 2) + "...";
      }
      parts.add(type + " " + name);
    }
    return String.join(", ", parts);
  }

  /**
   * The Signature attribute lists only the parameters written in source, so it is shorter than the
   * descriptor for constructors that javac gave leading or trailing synthetic parameters.
   */
  private static int signatureOffset(
      final ClassIr owner, final ClassIr.MethodIr m, final ClassUnit.MethodSource source) {
    final var signature = m.signature();
    if (signature == null || signature.parameters().size() == m.descriptor().parameterCount()) {
      return 0;
    }
    if (source.hiddenParameters() > 0) {
      return source.hiddenParameters();
    }
    final boolean innerConstructor =
        m.name().equals("<init>")
            && owner.fields().stream().anyMatch(f -> f.name().startsWith("this$"));
    return innerConstructor ? 1 : 0;
  }

  private static List<Stmt> trimmed(final List<Stmt> body) {
    if (body == null) {
      return null;
    }
    if (!body.isEmpty()
        && body.get(body.size() - 1) instanceof Stmt.Return r
        && r.value() == null) {
      return body.subList(0, body.size() - 1);
    }
    return body;
  }

  private static boolean isImplicitSuperCall(final Stmt s) {
    return s instanceof Stmt.ExprStmt e
        && e.expr() instanceof dev.rada.ir.Expr.Call c
        && c.kind() == dev.rada.ir.Expr.CallKind.SUPER_CONSTRUCTOR
        && c.args().isEmpty();
  }

  /**
   * A blank static final field may only be assigned by its simple name inside the static
   * initializer; the qualified form is a compile error.
   */
  private static List<Stmt> unqualifiedStaticTargets(
      final List<Stmt> body, final ClassDesc currentClass) {
    return dev.rada.ir.Stmts.mapAllBlocks(
        body,
        block ->
            block.stream()
                .map(
                    s ->
                        s instanceof Stmt.Assign a
                                && a.target() instanceof dev.rada.ir.Expr.FieldGet f
                                && f.target() == null
                                && f.owner().equals(currentClass)
                            ? new Stmt.Assign(
                                new dev.rada.ir.Expr.Var(
                                    new dev.rada.ir.Variable(f.name(), f.type(), false)),
                                a.value())
                            : s)
                .toList());
  }

  private static List<Stmt> withoutImplicitSuper(final List<Stmt> body) {
    if (!body.isEmpty() && isImplicitSuperCall(body.get(0))) {
      return body.subList(1, body.size());
    }
    return body;
  }

  private static boolean isImplicitDefaultConstructor(
      final ClassUnit unit, final ClassUnit.MethodSource source, final List<Stmt> body) {
    if (source.failure() != null
        || body == null
        || source.method().descriptor().parameterCount() != source.hiddenParameters()
        || source.compact()) {
      return false;
    }
    final long constructors =
        unit.methods().stream().filter(m -> m.method().name().equals("<init>")).count();
    if (constructors != 1 || withoutImplicitSuper(body).size() != 0) {
      return false;
    }
    if (unit.enumConstants() != null) {
      return true;
    }
    final int visibilityMask = Flags.PUBLIC | Flags.PROTECTED | Flags.PRIVATE;
    return (source.method().flags() & visibilityMask) == (unit.flags() & visibilityMask);
  }
}
