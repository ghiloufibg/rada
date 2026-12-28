package dev.rada.printer;

import dev.rada.core.RadaPrintException;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.ArrayLength;
import dev.rada.ir.Expr.ArrayLiteral;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Compare;
import dev.rada.ir.Expr.Conditional;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.InstanceOf;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.NewArray;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.Uninit;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Stmt;
import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.stream.Collectors;

final class ExprPrinter {
  static final int LOWEST = 0;
  private static final int TERNARY = 2;
  private static final int RELATIONAL = 9;
  private static final int UNARY = 13;
  private static final int PRIMARY = 15;

  private final TypeNamer names;
  private java.util.Map<dev.rada.ir.Variable, dev.rada.ir.GenericType> generics =
      java.util.Map.of();

  /** Sets the declared generic types of the locals of the method being printed. */
  void useGenerics(final java.util.Map<dev.rada.ir.Variable, dev.rada.ir.GenericType> types) {
    this.generics = types;
  }

  /** The type of a variable as declared, with type arguments when they are known. */
  String typeOf(final dev.rada.ir.Variable variable) {
    final dev.rada.ir.GenericType generic = generics.get(variable);
    return generic != null ? names.name(generic) : names.name(variable.type());
  }

  ExprPrinter(final TypeNamer names) {
    this.names = names;
  }

  String print(final Expr e) {
    return print(e, LOWEST);
  }

  String print(final Expr e, final int minPrecedence) {
    final String text = render(e);
    return precedence(e) < minPrecedence ? "(" + text + ")" : text;
  }

  private int precedence(final Expr e) {
    return switch (e) {
      case Binary b -> b.op().precedence;
      case Conditional c -> TERNARY;
      case Expr.LambdaExpr l -> 1;
      case Expr.SwitchExpr s -> 1;
      case InstanceOf i -> RELATIONAL;
      case Unary u -> UNARY;
      case Cast c -> UNARY;
      case Expr.GenericCast g -> UNARY;
      case Literal l -> isNegativeNumber(l) ? UNARY : PRIMARY;
      default -> PRIMARY;
    };
  }

  private String render(final Expr e) {
    return switch (e) {
      case Literal l -> literal(l);
      case Var v -> v.variable().name();
      case Uninit u -> throw new RadaPrintException("Uninitialized object leaked into output");
      case Compare c -> throw new RadaPrintException("Unconsumed comparison leaked into output");
      case Expr.Lambda l -> throw new RadaPrintException("Unresolved lambda leaked into output");
      case Expr.LambdaExpr l -> lambda(l);
      case Expr.MethodRef r ->
          (r.receiver() == null ? names.name(r.owner()) : print(r.receiver(), PRIMARY))
              + "::"
              + (r.name().equals("<init>") ? "new" : r.name());
      case Expr.RecordMethod r -> throw new RadaPrintException("Record method leaked into output");
      case Expr.GenericCast g -> "(" + names.name(g.target()) + ") " + print(g.operand(), UNARY);
      case Expr.SwitchExpr s -> switchExpression(s);
      case Expr.TypePattern p ->
          names.name(p.patternType())
              + " "
              + p.binding().name()
              + (p.guard() == null ? "" : " when " + print(p.guard()));
      case Expr.TypeSwitchIndex t ->
          throw new RadaPrintException(
              "Pattern switch was not recovered ("
                  + t.labels().size()
                  + " labels; record patterns are not supported)");
      case Binary b -> {
        final int p = b.op().precedence;
        yield print(b.left(), p) + " " + b.op().symbol + " " + print(b.right(), p + 1);
      }
      case Unary u -> {
        final String operand = print(u.operand(), UNARY);
        yield u.op().symbol
            + (operand.startsWith("-") && u.op().symbol.equals("-")
                ? "(" + operand + ")"
                : operand);
      }
      case Cast c -> "(" + names.name(c.type()) + ") " + print(c.operand(), UNARY);
      case FieldGet f ->
          f.target() == null
              ? names.name(f.owner()) + "." + f.name()
              : print(f.target(), PRIMARY) + "." + f.name();
      case ArrayGet a -> print(a.array(), PRIMARY) + "[" + print(a.index()) + "]";
      case ArrayLength a -> print(a.array(), PRIMARY) + ".length";
      case Call c -> call(c);
      case New n -> "new " + names.name(n.type()) + "(" + args(n.args()) + ")";
      case NewArray n -> newArray(n);
      case ArrayLiteral a -> "new " + names.name(a.type()) + " {" + args(a.elements()) + "}";
      case InstanceOf i ->
          print(i.operand(), RELATIONAL + 1)
              + " instanceof "
              + names.name(i.checked())
              + (i.binding() == null ? "" : " " + i.binding().name());
      case Conditional c ->
          print(c.condition(), TERNARY + 1)
              + " ? "
              + print(c.whenTrue(), TERNARY)
              + " : "
              + print(c.whenFalse(), TERNARY);
    };
  }

  private String switchExpression(final Expr.SwitchExpr s) {
    final String indent = "    ";
    final StringBuilder sb =
        new StringBuilder("switch (").append(print(s.selector())).append(") {\n");
    for (final Expr.SwitchExpr.Arm arm : s.arms()) {
      sb.append(indent);
      if (arm.isDefault()) {
        sb.append("default");
      } else {
        sb.append("case ")
            .append(arm.labels().stream().map(this::caseLabel).collect(Collectors.joining(", ")));
      }
      sb.append(" -> ");
      if (arm.body().isEmpty() && arm.value() != null) {
        sb.append(print(arm.value())).append(";\n");
      } else if (arm.value() == null
          && arm.body().size() == 1
          && arm.body().get(0) instanceof Stmt.Throw t) {
        sb.append("throw ").append(print(t.value())).append(";\n");
      } else {
        final StringBuilder block = new StringBuilder();
        new StmtPrinter(this, names, block).block(arm.body(), 2);
        sb.append("{\n").append(block);
        if (arm.value() != null) {
          sb.append(indent.repeat(2)).append("yield ").append(print(arm.value())).append(";\n");
        }
        sb.append(indent).append("}\n");
      }
    }
    return sb.append("}").toString();
  }

  /** Enum constants are written by simple name in case labels. */
  String caseLabel(final Expr label) {
    if (label instanceof FieldGet f && f.target() == null && f.type().equals(f.owner())) {
      return f.name();
    }
    return print(label);
  }

  private String lambda(final Expr.LambdaExpr l) {
    final List<String> names =
        l.parameters().stream().map(p -> p.name()).collect(Collectors.toList());
    final String parameters =
        names.size() == 1 ? names.get(0) : "(" + String.join(", ", names) + ")";
    final List<Stmt> body = l.body();
    if (body.size() == 1 && body.get(0) instanceof Stmt.Return r && r.value() != null) {
      return parameters + " -> " + print(r.value());
    }
    if (body.size() == 1 && body.get(0) instanceof Stmt.ExprStmt e) {
      return parameters + " -> " + print(e.expr());
    }
    final StringBuilder text = new StringBuilder();
    new StmtPrinter(this, this.names, text).block(body, 1);
    return parameters + " -> {\n" + text + "}";
  }

  private String call(final Call c) {
    final String args = args(c.args());
    return switch (c.kind()) {
      case STATIC -> names.name(c.owner()) + "." + c.name() + "(" + args + ")";
      case VIRTUAL, SPECIAL_PRIVATE ->
          print(c.target(), PRIMARY) + "." + c.name() + "(" + args + ")";
      case SUPER -> "super." + c.name() + "(" + args + ")";
      case INTERFACE_SUPER -> names.name(c.owner()) + ".super." + c.name() + "(" + args + ")";
      case THIS_CONSTRUCTOR -> "this(" + args + ")";
      case SUPER_CONSTRUCTOR -> "super(" + args + ")";
    };
  }

  private String args(final List<Expr> args) {
    return args.stream().map(this::print).collect(Collectors.joining(", "));
  }

  private String newArray(final NewArray n) {
    ClassDesc element = n.type();
    int depth = 0;
    while (element.isArray()) {
      element = element.componentType();
      depth++;
    }
    final StringBuilder sb = new StringBuilder("new ").append(names.name(element));
    for (final Expr dimension : n.dimensions()) {
      sb.append('[').append(print(dimension)).append(']');
    }
    for (int i = n.dimensions().size(); i < depth; i++) {
      sb.append("[]");
    }
    return sb.toString();
  }

  private static boolean isNegativeNumber(final Literal l) {
    return switch (l.value()) {
      case Integer i -> i < 0;
      case Long x -> x < 0;
      case Float f -> f < 0 || (f == 0 && 1 / f < 0);
      case Double d -> d < 0 || (d == 0 && 1 / d < 0);
      case null, default -> false;
    };
  }

  private String literal(final Literal l) {
    final Object v = l.value();
    return switch (v) {
      case null -> "null";
      case Boolean b -> b.toString();
      case Character c -> "'" + escape(String.valueOf(c), '\'') + "'";
      case Integer i -> i.toString();
      case Long x -> x + "L";
      case Float f -> floatLiteral(f);
      case Double d -> doubleLiteral(d);
      case String s -> "\"" + escape(s, '"') + "\"";
      case ClassDesc d -> names.name(d) + ".class";
      default -> throw new RadaPrintException("Unsupported literal " + v);
    };
  }

  private static String floatLiteral(final float f) {
    if (Float.isNaN(f)) {
      return "Float.NaN";
    }
    if (Float.isInfinite(f)) {
      return f > 0 ? "Float.POSITIVE_INFINITY" : "Float.NEGATIVE_INFINITY";
    }
    return Float.toString(f) + "f";
  }

  private static String doubleLiteral(final double d) {
    if (Double.isNaN(d)) {
      return "Double.NaN";
    }
    if (Double.isInfinite(d)) {
      return d > 0 ? "Double.POSITIVE_INFINITY" : "Double.NEGATIVE_INFINITY";
    }
    return Double.toString(d);
  }

  static String escape(final String s, final char quote) {
    final StringBuilder sb = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      final char c = s.charAt(i);
      switch (c) {
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        case '\b' -> sb.append("\\b");
        case '\f' -> sb.append("\\f");
        case '\\' -> sb.append("\\\\");
        default -> {
          if (c == quote) {
            sb.append('\\').append(c);
          } else if (c < 0x20 || c > 0x7e) {
            sb.append(String.format("\\u%04x", (int) c));
          } else {
            sb.append(c);
          }
        }
      }
    }
    return sb.toString();
  }
}
