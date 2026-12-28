package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

public sealed interface Expr {
  ClassDesc type();

  /** value is Integer, Long, Float, Double, String, ClassDesc, Boolean, Character or null. */
  record Literal(Object value, ClassDesc type) implements Expr {}

  record Var(Variable variable) implements Expr {
    @Override
    public ClassDesc type() {
      return variable.type();
    }
  }

  /** The object under construction between {@code new} and its constructor call. */
  record Uninit(int id, ClassDesc type) implements Expr {}

  enum BinaryOp {
    ADD("+", 11),
    SUB("-", 11),
    MUL("*", 12),
    DIV("/", 12),
    REM("%", 12),
    SHL("<<", 10),
    SHR(">>", 10),
    USHR(">>>", 10),
    AND("&", 7),
    OR("|", 5),
    XOR("^", 6),
    EQ("==", 8),
    NE("!=", 8),
    LT("<", 9),
    LE("<=", 9),
    GT(">", 9),
    GE(">=", 9),
    LAND("&&", 4),
    LOR("||", 3);

    public final String symbol;
    public final int precedence;

    BinaryOp(final String symbol, final int precedence) {
      this.symbol = symbol;
      this.precedence = precedence;
    }

    public boolean isComparison() {
      return this == EQ || this == NE || this == LT || this == LE || this == GT || this == GE;
    }

    public BinaryOp negated() {
      return switch (this) {
        case EQ -> NE;
        case NE -> EQ;
        case LT -> GE;
        case GE -> LT;
        case GT -> LE;
        case LE -> GT;
        default -> throw new IllegalStateException("not a comparison: " + this);
      };
    }
  }

  record Binary(BinaryOp op, Expr left, Expr right, ClassDesc type) implements Expr {}

  enum UnaryOp {
    NEG("-"),
    BITNOT("~"),
    NOT("!");

    public final String symbol;

    UnaryOp(final String symbol) {
      this.symbol = symbol;
    }
  }

  record Unary(UnaryOp op, Expr operand, ClassDesc type) implements Expr {}

  record Cast(ClassDesc type, Expr operand) implements Expr {}

  /** target is null for static fields. */
  record FieldGet(Expr target, ClassDesc owner, String name, ClassDesc type) implements Expr {}

  record ArrayGet(Expr array, Expr index, ClassDesc type) implements Expr {}

  record ArrayLength(Expr array) implements Expr {
    @Override
    public ClassDesc type() {
      return Types.INT;
    }
  }

  enum CallKind {
    VIRTUAL,
    STATIC,
    SPECIAL_PRIVATE,
    SUPER,
    INTERFACE_SUPER,
    THIS_CONSTRUCTOR,
    SUPER_CONSTRUCTOR
  }

  /** target is null for static calls and constructor calls. */
  record Call(
      CallKind kind,
      Expr target,
      ClassDesc owner,
      String name,
      MethodTypeDesc descriptor,
      List<Expr> args)
      implements Expr {
    public Call {
      args = List.copyOf(args);
    }

    @Override
    public ClassDesc type() {
      return descriptor.returnType();
    }
  }

  record New(ClassDesc type, MethodTypeDesc constructor, List<Expr> args) implements Expr {
    public New {
      args = List.copyOf(args);
    }
  }

  /** type is the array type; dimensions are the explicit sizes. */
  record NewArray(ClassDesc type, List<Expr> dimensions) implements Expr {
    public NewArray {
      dimensions = List.copyOf(dimensions);
    }
  }

  record ArrayLiteral(ClassDesc type, List<Expr> elements) implements Expr {
    public ArrayLiteral {
      elements = List.copyOf(elements);
    }
  }

  /** binding is the pattern variable of {@code x instanceof T v}, or null for a plain test. */
  record InstanceOf(Expr operand, ClassDesc checked, Variable binding) implements Expr {
    @Override
    public ClassDesc type() {
      return Types.BOOLEAN;
    }
  }

  record Conditional(Expr condition, Expr whenTrue, Expr whenFalse, ClassDesc type)
      implements Expr {}

  /** Result of lcmp/fcmp/dcmp; only appears transiently before a branch consumes it. */
  record Compare(Expr left, Expr right, boolean nanGreater) implements Expr {
    @Override
    public ClassDesc type() {
      return Types.INT;
    }
  }

  /**
   * A lambda or method reference as javac left it: an invokedynamic that captures values and
   * targets an implementation method. It is replaced by {@link LambdaExpr} or {@link MethodRef}
   * once all methods of the class are known.
   */
  record Lambda(
      ClassDesc type,
      String samName,
      MethodTypeDesc samDescriptor,
      Handle implementation,
      List<Expr> captured)
      implements Expr {
    public Lambda {
      captured = List.copyOf(captured);
    }
  }

  record LambdaExpr(ClassDesc type, List<Variable> parameters, List<Stmt> body) implements Expr {
    public LambdaExpr {
      parameters = List.copyOf(parameters);
      body = List.copyOf(body);
    }
  }

  /** receiver is null for static and unbound references and for constructors. */
  record MethodRef(ClassDesc type, Expr receiver, ClassDesc owner, String name) implements Expr {}

  /**
   * A switch used as a value. Each arm computes its result with a final yield of value; an arm that
   * only throws has a null value.
   */
  record SwitchExpr(Expr selector, List<Arm> arms, ClassDesc type) implements Expr {
    public SwitchExpr {
      arms = List.copyOf(arms);
    }

    public record Arm(List<Expr> labels, boolean isDefault, List<Stmt> body, Expr value) {
      public Arm {
        labels = List.copyOf(labels);
        body = List.copyOf(body);
      }
    }
  }

  /** A cast to a type variable or parameterised type, which the bytecode erases. */
  record GenericCast(GenericType target, ClassDesc erased, Expr operand) implements Expr {
    @Override
    public ClassDesc type() {
      return erased;
    }
  }

  /** The compiler-generated record method ({@code toString}, {@code hashCode}, {@code equals}). */
  record RecordMethod(String name, ClassDesc type) implements Expr {}

  /**
   * The index javac computes for a pattern switch: which label matches the subject, searching from
   * restart. Labels are ClassDesc, String, Integer or enum constants; it only exists transiently.
   */
  record TypeSwitchIndex(Expr subject, Expr restart, List<Object> labels) implements Expr {
    public TypeSwitchIndex {
      labels = List.copyOf(labels);
    }

    @Override
    public ClassDesc type() {
      return Types.INT;
    }
  }

  /** A type pattern used as a case label, with its optional {@code when} guard. */
  record TypePattern(ClassDesc patternType, Variable binding, Expr guard) implements Expr {
    @Override
    public ClassDesc type() {
      return patternType;
    }
  }
}
