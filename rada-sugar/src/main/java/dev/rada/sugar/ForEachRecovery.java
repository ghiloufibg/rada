package dev.rada.sugar;

import dev.rada.ir.Expr;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.ArrayLength;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.Var;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Stmts;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.List;

/**
 * Recovers the enhanced for statement. Over an array javac copies the array and its length into
 * temporaries and counts an index; over an Iterable it calls iterator, hasNext and next.
 */
public final class ForEachRecovery {
  private ForEachRecovery() {}

  public static List<Stmt> apply(final List<Stmt> body) {
    final List<Stmt> recovered = Stmts.mapAllBlocks(body, block -> recover(block, body));
    final java.util.Set<Variable> loopVariables = new java.util.HashSet<>();
    Stmts.forEachStatement(
        recovered,
        s -> {
          if (s instanceof Stmt.ForEach f) {
            loopVariables.add(f.variable());
          }
        });
    if (loopVariables.isEmpty()) {
      return recovered;
    }
    // Two loops that both name their variable `bound` share one Variable, so declaration placement
    // declared it up front; each foreach declares its own, and the extra declaration would clash.
    return Stmts.mapAllBlocks(
        recovered,
        block ->
            block.stream()
                .filter(
                    s ->
                        !(s instanceof Stmt.Declare d
                            && d.init() == null
                            && loopVariables.contains(d.variable())
                            && !usedOutsideLoops(recovered, d.variable())))
                .toList());
  }

  /** True when v is mentioned anywhere except inside a foreach that declares it. */
  private static boolean usedOutsideLoops(final List<Stmt> block, final Variable v) {
    for (final Stmt s : block) {
      if (s instanceof Stmt.ForEach f && f.variable().equals(v)) {
        if (Exprs.mentions(f.iterable(), v)) {
          return true;
        }
        continue;
      }
      if (s instanceof Stmt.Declare d && d.variable().equals(v) && d.init() == null) {
        continue;
      }
      for (final Expr e : Stmts.expressions(s)) {
        if (Exprs.mentions(e, v)) {
          return true;
        }
      }
      for (final List<Stmt> inner : Stmts.blocks(s)) {
        if (usedOutsideLoops(inner, v)) {
          return true;
        }
      }
    }
    return false;
  }

  private static List<Stmt> recover(final List<Stmt> block, final List<Stmt> whole) {
    final List<Stmt> result = new ArrayList<>(block);
    for (int i = 0; i < result.size(); i++) {
      if (tryArray(result, i, whole) || tryIterator(result, i, whole)) {
        i = Math.max(-1, i - 1);
      }
    }
    return result;
  }

  // for (T x : array): arr = expr; len = arr.length; for (i = 0; i < len; i++) { T x = arr[i]; ...
  // }
  private static boolean tryArray(final List<Stmt> block, final int index, final List<Stmt> whole) {
    if (index + 2 >= block.size()) {
      return false;
    }
    final Assigned array = assigned(block.get(index));
    final Assigned length = assigned(block.get(index + 1));
    if (array == null
        || length == null
        || !(length.value() instanceof ArrayLength l)
        || !l.array().equals(new Var(array.variable()))
        || !(block.get(index + 2) instanceof Stmt.For loop)
        || loop.init().size() != 1
        || loop.update().size() != 1) {
      return false;
    }
    final Assigned counter = assigned(loop.init().get(0));
    if (counter == null
        || !(counter.value() instanceof Literal zero)
        || !Integer.valueOf(0).equals(zero.value())) {
      return false;
    }
    final Var counterRef = new Var(counter.variable());
    if (!(loop.condition() instanceof Binary condition)
        || condition.op() != BinaryOp.LT
        || !condition.left().equals(counterRef)
        || !condition.right().equals(new Var(length.variable()))
        || !isIncrement(loop.update().get(0), counter.variable())) {
      return false;
    }
    if (loop.body().isEmpty()) {
      return false;
    }
    final Assigned element = assigned(loop.body().get(0));
    if (element == null
        || !(element.value() instanceof ArrayGet get)
        || !get.array().equals(new Var(array.variable()))
        || !get.index().equals(counterRef)) {
      return false;
    }
    final List<Stmt> rest = loop.body().subList(1, loop.body().size());
    for (final Variable v : List.of(array.variable(), length.variable(), counter.variable())) {
      if (Stmts.mentions(rest, v)
          || mentions(whole, v) != expectedMentions(v, array, length, counter)) {
        return false;
      }
    }
    block.set(index, new Stmt.ForEach(element.variable(), array.value(), rest));
    block.remove(index + 2);
    block.remove(index + 1);
    return true;
  }

  private static int expectedMentions(
      final Variable v, final Assigned array, final Assigned length, final Assigned counter) {
    if (v.equals(array.variable())) {
      return 3;
    }
    if (v.equals(length.variable())) {
      return 2;
    }
    return 5;
  }

  // for (T x : iterable): it = iterable.iterator(); while (it.hasNext()) { T x = (T) it.next(); ...
  // }
  private static boolean tryIterator(
      final List<Stmt> block, final int index, final List<Stmt> whole) {
    if (index + 1 >= block.size()) {
      return false;
    }
    final Assigned iterator = assigned(block.get(index));
    if (iterator == null
        || !(iterator.value() instanceof Call source)
        || !source.name().equals("iterator")
        || source.target() == null
        || !(block.get(index + 1) instanceof Stmt.While loop)
        || !(loop.condition() instanceof Call hasNext)
        || !hasNext.name().equals("hasNext")
        || !new Var(iterator.variable()).equals(hasNext.target())
        || loop.body().isEmpty()) {
      return false;
    }
    final Assigned element = assigned(loop.body().get(0));
    if (element == null) {
      return false;
    }
    Expr value = element.value();
    if (value instanceof Cast c) {
      value = c.operand();
    }
    if (!(value instanceof Call next)
        || !next.name().equals("next")
        || !new Var(iterator.variable()).equals(next.target())) {
      return false;
    }
    final List<Stmt> rest = loop.body().subList(1, loop.body().size());
    if (Stmts.mentions(rest, iterator.variable()) || mentions(whole, iterator.variable()) != 3) {
      return false;
    }
    block.set(index, new Stmt.ForEach(element.variable(), source.target(), rest));
    block.remove(index + 1);
    return true;
  }

  private record Assigned(Variable variable, Expr value) {}

  private static Assigned assigned(final Stmt s) {
    if (s instanceof Stmt.Declare d && d.init() != null) {
      return new Assigned(d.variable(), d.init());
    }
    if (s instanceof Stmt.Assign a && a.target() instanceof Var v) {
      return new Assigned(v.variable(), a.value());
    }
    return null;
  }

  private static boolean isIncrement(final Stmt s, final Variable v) {
    return s instanceof Stmt.Assign a
        && a.target().equals(new Var(v))
        && a.value() instanceof Binary b
        && b.op() == BinaryOp.ADD
        && b.left().equals(new Var(v))
        && b.right() instanceof Literal l
        && Integer.valueOf(1).equals(l.value());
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
