package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A switch on a string compiles to two switches: the first on hashCode, whose cases check equals
 * and store the number of the matching label, the second on that number. This folds them back.
 */
public final class StringSwitchRecovery {
  private StringSwitchRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    return Stmts.mapAllBlocks(body, block -> recover(block, body));
  }

  private record Assigned(Variable variable, Expr value) {}

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i + 3 < result.size(); i++) {
      final Assigned subject = assigned(result.get(i));
      final Assigned index = assigned(result.get(i + 1));
      if (subject == null
          || index == null
          || !subject.variable().type().equals(Types.STRING)
          || !(index.value() instanceof Literal minusOne)
          || !Integer.valueOf(-1).equals(minusOne.value())
          || !(result.get(i + 2) instanceof Stmt.Switch hashing)
          || !isHashCode(hashing.selector(), subject.variable())) {
        continue;
      }
      // declarations of later join variables may sit between the two switches
      int selectingIndex = i + 3;
      while (selectingIndex < result.size()
          && result.get(selectingIndex) instanceof Stmt.Declare d
          && d.init() == null) {
        selectingIndex++;
      }
      if (selectingIndex >= result.size()
          || !(result.get(selectingIndex) instanceof Stmt.Switch selecting)
          || !new Var(index.variable()).equals(selecting.selector())) {
        continue;
      }
      final Map<Integer, String> labels = new HashMap<>();
      for (final Stmt.SwitchCase c : hashing.cases()) {
        if (!collect(c.body(), subject.variable(), index.variable(), labels)) {
          labels.clear();
          break;
        }
      }
      if (labels.isEmpty()
          || mentions(whole, subject.variable()) != 2 + labels.size()
          || mentions(whole, index.variable()) != 2 + labels.size()) {
        continue;
      }
      final List<Stmt.SwitchCase> cases = new ArrayList<>();
      boolean complete = true;
      for (final Stmt.SwitchCase c : selecting.cases()) {
        final List<Expr> converted = new ArrayList<>();
        for (final Expr label : c.labels()) {
          final String text =
              label instanceof Literal l && l.value() instanceof Integer k ? labels.get(k) : null;
          if (text == null) {
            complete = false;
          } else {
            converted.add(new Literal(text, Types.STRING));
          }
        }
        cases.add(new Stmt.SwitchCase(converted, c.isDefault(), c.body()));
      }
      if (!complete) {
        continue;
      }
      final List<Stmt> declarations = new ArrayList<>(result.subList(i + 3, selectingIndex));
      for (int k = selectingIndex; k > i; k--) {
        result.remove(k);
      }
      result.set(i, new Stmt.Switch(subject.value(), cases));
      result.addAll(i, declarations);
    }
    return result;
  }

  private static Assigned assigned(final Stmt s) {
    if (s instanceof Stmt.Declare d && d.init() != null) {
      return new Assigned(d.variable(), d.init());
    }
    if (s instanceof Stmt.Assign a && a.target() instanceof Var v) {
      return new Assigned(v.variable(), a.value());
    }
    return null;
  }

  private static boolean isHashCode(final Expr selector, final Variable subject) {
    return selector instanceof Call c
        && c.name().equals("hashCode")
        && c.args().isEmpty()
        && new Var(subject).equals(c.target());
  }

  /** The body of a hash case: an if-else chain of equals tests, each recording a label number. */
  private static boolean collect(
      final List<Stmt> body,
      final Variable subject,
      final Variable index,
      final Map<Integer, String> labels) {
    for (final Stmt s : body) {
      if (s instanceof Stmt.Break) {
        continue;
      }
      if (!(s instanceof Stmt.If test)) {
        return false;
      }
      Expr condition = test.condition();
      List<Stmt> matched = test.thenBranch();
      List<Stmt> other = test.elseBranch();
      if (condition instanceof Unary not && not.op() == UnaryOp.NOT) {
        condition = not.operand();
        matched = test.elseBranch();
        other = test.thenBranch();
      }
      if (!(condition instanceof Call equals)
          || !equals.name().equals("equals")
          || !new Var(subject).equals(equals.target())
          || equals.args().size() != 1
          || !(equals.args().get(0) instanceof Literal text)
          || !(text.value() instanceof String label)
          || matched.size() != 1
          || !(matched.get(0) instanceof Stmt.Assign store)
          || !new Var(index).equals(store.target())
          || !(store.value() instanceof Literal number)
          || !(number.value() instanceof Integer k)) {
        return false;
      }
      labels.put(k, label);
      if (!collect(other, subject, index, labels)) {
        return false;
      }
    }
    return true;
  }

  private static int mentions(final List<Stmt> whole, final Variable v) {
    final int[] count = {0};
    Stmts.forEachStatement(
        whole,
        s -> {
          for (final Expr e : Stmts.expressions(s)) {
            Exprs.transform(
                e,
                x -> {
                  if (x instanceof Var u && u.variable().equals(v)) {
                    count[0]++;
                  }
                  return x;
                });
          }
          if (s instanceof Stmt.Declare d && d.variable().equals(v)) {
            count[0]++;
          }
        });
    return count[0];
  }
}
