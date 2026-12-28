package dev.rada.printer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.rada.core.RadaPrintException;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExprPrinterTest {
  private final TypeNamer names = new TypeNamer("p", Map.of(), Map.of());
  private final ExprPrinter printer = new ExprPrinter(names);

  private static Expr v(final String name) {
    return new Var(new Variable(name, Types.INT, false));
  }

  private static Expr bin(final BinaryOp op, final Expr l, final Expr r) {
    return new Binary(op, l, r, Types.INT);
  }

  @Test
  void parenthesises_only_when_precedence_requires() {
    assertThat(printer.print(bin(BinaryOp.ADD, v("a"), bin(BinaryOp.MUL, v("b"), v("c")))))
        .isEqualTo("a + b * c");
    assertThat(printer.print(bin(BinaryOp.MUL, bin(BinaryOp.ADD, v("a"), v("b")), v("c"))))
        .isEqualTo("(a + b) * c");
  }

  @Test
  void keeps_right_nested_operands_of_left_associative_operators() {
    assertThat(printer.print(bin(BinaryOp.SUB, v("a"), bin(BinaryOp.SUB, v("b"), v("c")))))
        .isEqualTo("a - (b - c)");
    assertThat(printer.print(bin(BinaryOp.SUB, bin(BinaryOp.SUB, v("a"), v("b")), v("c"))))
        .isEqualTo("a - b - c");
  }

  @Test
  void never_prints_adjacent_minus_signs() {
    final Expr negated = new Unary(UnaryOp.NEG, new Literal(-1, Types.INT), Types.INT);
    assertThat(printer.print(negated)).isEqualTo("-(-1)");
    assertThat(printer.print(bin(BinaryOp.SUB, v("a"), new Literal(-1, Types.INT))))
        .isEqualTo("a - -1");
  }

  @Test
  void escapes_string_and_char_literals() {
    assertThat(printer.print(new Literal("a\"b\\c\né", Types.STRING)))
        .isEqualTo("\"a\\\"b\\\\c\\n\\u00e9\"");
    assertThat(printer.print(new Literal('\'', Types.CHAR))).isEqualTo("'\\''");
  }

  @Test
  void prints_special_floating_point_values_as_valid_java() {
    assertThat(printer.print(new Literal(Float.NaN, Types.FLOAT))).isEqualTo("Float.NaN");
    assertThat(printer.print(new Literal(Double.NEGATIVE_INFINITY, Types.DOUBLE)))
        .isEqualTo("Double.NEGATIVE_INFINITY");
    assertThat(printer.print(new Literal(1.5f, Types.FLOAT))).isEqualTo("1.5f");
    assertThat(printer.print(new Literal(Long.MIN_VALUE, Types.LONG)))
        .isEqualTo("-9223372036854775808L");
  }

  @Test
  void names_types_with_imports_and_nesting() {
    final TypeNamer nested =
        new TypeNamer("p", Map.of("p/Outer$In", "p/Outer"), Map.of("p/Outer$In", "In"));
    assertThat(nested.name(ClassDesc.of("java.util.List"))).isEqualTo("List");
    assertThat(nested.name(ClassDesc.of("java.awt.List"))).isEqualTo("java.awt.List");
    assertThat(nested.name(ClassDesc.of("p.Outer$In"))).isEqualTo("Outer.In");
    assertThat(nested.name(ClassDesc.of("java.util.Map$Entry"))).isEqualTo("Map.Entry");
    assertThat(nested.name(Types.INT.arrayType().arrayType())).isEqualTo("int[][]");
    assertThat(nested.imports()).containsOnlyKeys("List", "Map");
  }

  @Test
  void negation_keeps_floating_point_semantics() {
    final Expr floatCompare =
        new Binary(
            BinaryOp.LT,
            new Var(new Variable("x", Types.DOUBLE, false)),
            new Var(new Variable("y", Types.DOUBLE, false)),
            Types.BOOLEAN);
    assertThat(printer.print(Exprs.negate(floatCompare))).isEqualTo("!(x < y)");
    final Expr intCompare = new Binary(BinaryOp.LT, v("a"), v("b"), Types.BOOLEAN);
    assertThat(printer.print(Exprs.negate(intCompare))).isEqualTo("a >= b");
  }

  @Test
  void refuses_to_print_uninitialised_objects() {
    assertThatThrownBy(() -> printer.print(new Expr.Uninit(1, Types.OBJECT)))
        .isInstanceOf(RadaPrintException.class);
  }
}
