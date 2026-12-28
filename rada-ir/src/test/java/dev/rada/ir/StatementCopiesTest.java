package dev.rada.ir;

import static org.assertj.core.api.Assertions.assertThat;

import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatementCopiesTest {
  private static Variable v(final String name) {
    return new Variable(name, Types.INT, false);
  }

  private static Stmt assign(final Variable target, final int value) {
    return new Stmt.Assign(new Var(target), new Literal(value, Types.INT));
  }

  private static Stmt ret(final Variable value) {
    return new Stmt.Return(new Var(value));
  }

  @Test
  void statements_that_differ_only_in_variable_names_are_copies() {
    final List<Stmt> first = List.of(assign(v("x"), 1), assign(v("count"), 2));
    final List<Stmt> second = List.of(assign(v("y"), 1), assign(v("count"), 2));
    assertThat(StatementCopies.sameUpToRenaming(first, second)).isTrue();
  }

  @Test
  void a_different_value_or_shape_is_not_a_copy() {
    assertThat(
            StatementCopies.sameUpToRenaming(
                List.of(assign(v("x"), 1)), List.of(assign(v("x"), 2))))
        .isFalse();
    assertThat(
            StatementCopies.sameUpToRenaming(
                List.of(assign(v("x"), 1), assign(v("y"), 1)),
                List.of(assign(v("x"), 1), assign(v("x"), 1))))
        .isFalse();
  }

  @Test
  void a_copy_before_a_return_and_at_the_end_is_removed() {
    final Variable total = v("total");
    final Stmt cleanup = assign(total, 0);
    final List<Stmt> body =
        List.of(
            new Stmt.If(
                new Literal(true, Types.BOOLEAN),
                List.of(assign(v("a"), 1), cleanup, ret(v("a"))),
                List.of()),
            assign(v("b"), 2),
            cleanup);

    final List<Stmt> stripped = StatementCopies.strip(body, List.of(cleanup));

    assertThat(stripped).hasSize(2);
    assertThat(((Stmt.If) stripped.get(0)).thenBranch()).hasSize(2);
    assertThat(stripped.get(1)).isEqualTo(assign(v("b"), 2));
  }

  @Test
  void a_matching_statement_in_the_middle_of_the_body_is_kept() {
    final Variable total = v("total");
    final Stmt same = assign(total, 0);
    final List<Stmt> body = List.of(same, assign(v("b"), 2), assign(v("c"), 3));
    assertThat(StatementCopies.strip(body, List.of(same))).isEqualTo(body);
  }

  @Test
  void an_empty_copy_changes_nothing() {
    final List<Stmt> body = List.of(assign(v("a"), 1));
    assertThat(StatementCopies.strip(body, List.of())).isEqualTo(body);
  }
}
