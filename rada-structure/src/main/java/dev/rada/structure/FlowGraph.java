package dev.rada.structure;

import dev.rada.ir.Cfg;
import dev.rada.ir.Expr;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import dev.rada.ir.Types;
import dev.rada.ir.Variable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Mutable copy of the reachable part of a CFG that the structurer simplifies in place. */
final class FlowGraph {
  record Node(List<Stmt> statements, Cfg.Terminator terminator) {}

  private final Map<Integer, Node> nodes = new TreeMap<>();
  private final int entry;
  private final Set<Integer> pinned = new HashSet<>();

  FlowGraph(final Cfg cfg) {
    this.entry = cfg.entry();
    final Map<Integer, List<Integer>> successors = new HashMap<>();
    for (final Cfg.Block b : cfg.blocks()) {
      successors.put(b.id(), b.terminator().successors());
    }
    final Set<Integer> reachable = new HashSet<>(Dominance.reversePostOrder(entry, successors));
    final Map<Integer, Integer> blockByFirstInsn = new HashMap<>();
    cfg.blocks().forEach(b -> blockByFirstInsn.put(b.firstInsn(), b.id()));
    for (final Cfg.TryRange r : cfg.tryRanges()) {
      reachable.addAll(Dominance.reversePostOrder(r.handlerBlock(), successors));
      pinned.add(r.handlerBlock());
      pinned.add(blockByFirstInsn.get(r.startInsn()));
    }
    for (final Cfg.Block b : cfg.blocks()) {
      if (reachable.contains(b.id())) {
        nodes.put(b.id(), new Node(b.statements(), b.terminator()));
      }
    }
  }

  int entry() {
    return entry;
  }

  Map<Integer, Node> nodes() {
    return nodes;
  }

  Node node(final int id) {
    return nodes.get(id);
  }

  Map<Integer, List<Integer>> successors() {
    final Map<Integer, List<Integer>> result = new LinkedHashMap<>();
    nodes.forEach((id, n) -> result.put(id, n.terminator().successors()));
    return result;
  }

  Map<Integer, List<Integer>> predecessors() {
    final Map<Integer, List<Integer>> result = new HashMap<>();
    nodes.keySet().forEach(id -> result.put(id, new ArrayList<>()));
    nodes.forEach((id, n) -> n.terminator().successors().forEach(s -> result.get(s).add(id)));
    return result;
  }

  /**
   * A {@code when} guard compiles to a test right after the binding whose failure branch stores the
   * next restart index and jumps back to the pattern switch. Folding that edge into a Guard
   * statement removes the loop and leaves a plain switch.
   */
  void foldPatternGuards() {
    for (final int header : new ArrayList<>(nodes.keySet())) {
      final Node head = nodes.get(header);
      if (head == null
          || !(head.terminator() instanceof Cfg.Terminator.Switch sw)
          || !(sw.selector() instanceof Expr.TypeSwitchIndex index)
          || !(index.restart() instanceof Expr.Var restart)) {
        continue;
      }
      for (final int caseBlock : sw.successors()) {
        final Node node = nodes.get(caseBlock);
        if (node == null || !(node.terminator() instanceof Cfg.Terminator.Branch b)) {
          continue;
        }
        final boolean falseRestarts = restartsAt(b.whenFalse(), header, restart.variable());
        final boolean trueRestarts = restartsAt(b.whenTrue(), header, restart.variable());
        if (falseRestarts == trueRestarts) {
          continue;
        }
        final Expr guard = falseRestarts ? b.condition() : Exprs.negate(b.condition());
        final int body = falseRestarts ? b.whenTrue() : b.whenFalse();
        final int failure = falseRestarts ? b.whenFalse() : b.whenTrue();
        final List<Stmt> statements = new ArrayList<>(node.statements());
        statements.add(new Stmt.Guard(guard));
        nodes.put(caseBlock, new Node(statements, new Cfg.Terminator.Goto(body)));
        if (predecessors().get(failure).isEmpty()) {
          nodes.remove(failure);
        }
      }
    }
  }

  /** A block that only stores a restart index and returns to the pattern switch. */
  private boolean restartsAt(final int block, final int header, final Variable restart) {
    final Node node = nodes.get(block);
    return node != null
        && node.statements().size() == 1
        && node.statements().get(0) instanceof Stmt.Assign a
        && a.target().equals(new Expr.Var(restart))
        && a.value() instanceof Expr.Literal
        && node.terminator() instanceof Cfg.Terminator.Goto g
        && g.target() == header;
  }

  /**
   * {@code if (x instanceof T) { v = (T) x; ... }} is how javac compiles a pattern test: a plain
   * instanceof, then the cast into the binding variable. Folding the cast into the test makes the
   * binding part of the condition, so that conditions mentioning it can be merged like any other.
   */
  void foldPatternBindings() {
    final Map<Integer, List<Integer>> preds = predecessors();
    for (final int id : new ArrayList<>(nodes.keySet())) {
      final Node node = nodes.get(id);
      if (node == null || !(node.terminator() instanceof Cfg.Terminator.Branch b)) {
        continue;
      }
      Expr.InstanceOf test = null;
      boolean negated = false;
      if (b.condition() instanceof Expr.Unary u
          && u.op() == Expr.UnaryOp.NOT
          && u.operand() instanceof Expr.InstanceOf io) {
        test = io;
        negated = true;
      } else if (b.condition() instanceof Expr.InstanceOf io) {
        test = io;
      }
      if (test == null || test.binding() != null || !(test.operand() instanceof Expr.Var)) {
        continue;
      }
      final int bindingBlock = negated ? b.whenFalse() : b.whenTrue();
      final Node target = nodes.get(bindingBlock);
      if (target == null
          || preds.get(bindingBlock).size() != 1
          || target.statements().isEmpty()
          || !(target.statements().get(0) instanceof Stmt.Assign a)
          || !(a.target() instanceof Expr.Var v)
          || !v.variable().type().equals(test.checked())
          || !(a.value() instanceof Expr.Cast c)
          || !c.type().equals(test.checked())
          || !c.operand().equals(test.operand())) {
        continue;
      }
      final Expr bound = new Expr.InstanceOf(test.operand(), test.checked(), v.variable());
      final Expr condition =
          negated ? new Expr.Unary(Expr.UnaryOp.NOT, bound, Types.BOOLEAN) : bound;
      nodes.put(
          id,
          new Node(
              node.statements(),
              new Cfg.Terminator.Branch(condition, b.whenTrue(), b.whenFalse())));
      nodes.put(
          bindingBlock,
          new Node(
              target.statements().subList(1, target.statements().size()), target.terminator()));
    }
  }

  /**
   * Bypasses blocks that only jump somewhere else, which javac leaves behind for break/continue.
   */
  void threadJumps() {
    boolean changed = true;
    while (changed) {
      changed = false;
      for (final int id : new ArrayList<>(nodes.keySet())) {
        final Node node = nodes.get(id);
        if (id == entry
            || pinned.contains(id)
            || node == null
            || !node.statements().isEmpty()
            || !(node.terminator() instanceof Cfg.Terminator.Goto g)
            || g.target() == id) {
          continue;
        }
        redirect(id, g.target());
        nodes.remove(id);
        changed = true;
      }
    }
    for (final var e : new ArrayList<>(nodes.entrySet())) {
      if (e.getValue().terminator() instanceof Cfg.Terminator.Branch b
          && b.whenTrue() == b.whenFalse()) {
        final List<Stmt> statements = new ArrayList<>(e.getValue().statements());
        if (b.condition() instanceof Expr.Call) {
          statements.add(new Stmt.ExprStmt(b.condition()));
        }
        nodes.put(e.getKey(), new Node(statements, new Cfg.Terminator.Goto(b.whenTrue())));
      }
    }
  }

  private void redirect(final int from, final int to) {
    for (final var e : new ArrayList<>(nodes.entrySet())) {
      final Cfg.Terminator t = e.getValue().terminator();
      final Cfg.Terminator rewritten =
          switch (t) {
            case Cfg.Terminator.Goto g -> g.target() == from ? new Cfg.Terminator.Goto(to) : g;
            case Cfg.Terminator.Branch b ->
                new Cfg.Terminator.Branch(
                    b.condition(),
                    b.whenTrue() == from ? to : b.whenTrue(),
                    b.whenFalse() == from ? to : b.whenFalse());
            case Cfg.Terminator.Switch s ->
                new Cfg.Terminator.Switch(
                    s.selector(),
                    s.keys(),
                    s.targets().stream().map(x -> x == from ? to : x).toList(),
                    s.defaultTarget() == from ? to : s.defaultTarget());
            case Cfg.Terminator.End end -> end;
          };
      if (rewritten != t) {
        nodes.put(e.getKey(), new Node(e.getValue().statements(), rewritten));
      }
    }
  }

  /**
   * Collapses chains of conditional branches that javac produces for {@code &&} and {@code ||} into
   * single branches with combined conditions.
   */
  void mergeConditions() {
    boolean changed = true;
    while (changed) {
      changed = false;
      final Map<Integer, List<Integer>> preds = predecessors();
      for (final int id : new ArrayList<>(nodes.keySet())) {
        final Node node = nodes.get(id);
        if (node == null || !(node.terminator() instanceof Cfg.Terminator.Branch b)) {
          continue;
        }
        if (tryAnd(id, node, b, preds) || tryOr(id, node, b, preds)) {
          changed = true;
          break;
        }
      }
    }
  }

  private boolean mergeable(
      final int target, final int from, final Map<Integer, List<Integer>> preds) {
    final Node n = nodes.get(target);
    return n != null
        && target != from
        && target != entry
        && !pinned.contains(target)
        && n.statements().isEmpty()
        && n.terminator() instanceof Cfg.Terminator.Branch
        && preds.get(target).size() == 1
        && preds.get(target).get(0) == from;
  }

  private static Expr and(final Expr a, final Expr b) {
    return new Binary(BinaryOp.LAND, a, b, Types.BOOLEAN);
  }

  private static Expr or(final Expr a, final Expr b) {
    return new Binary(BinaryOp.LOR, a, b, Types.BOOLEAN);
  }

  /** b: if (c1) goto second else goto F; second: if (c2) goto T2 else goto F2. */
  private boolean tryAnd(
      final int id,
      final Node node,
      final Cfg.Terminator.Branch b,
      final Map<Integer, List<Integer>> preds) {
    final int second = b.whenTrue();
    if (!mergeable(second, id, preds)) {
      return false;
    }
    final Cfg.Terminator.Branch s = (Cfg.Terminator.Branch) nodes.get(second).terminator();
    final Cfg.Terminator merged;
    if (s.whenFalse() == b.whenFalse()) {
      merged =
          new Cfg.Terminator.Branch(and(b.condition(), s.condition()), s.whenTrue(), b.whenFalse());
    } else if (s.whenTrue() == b.whenFalse()) {
      merged =
          new Cfg.Terminator.Branch(
              and(b.condition(), Exprs.negate(s.condition())), s.whenFalse(), b.whenFalse());
    } else {
      return false;
    }
    nodes.put(id, new Node(node.statements(), merged));
    nodes.remove(second);
    return true;
  }

  /** b: if (c1) goto T else goto second; second: if (c2) goto T2 else goto F2. */
  private boolean tryOr(
      final int id,
      final Node node,
      final Cfg.Terminator.Branch b,
      final Map<Integer, List<Integer>> preds) {
    final int second = b.whenFalse();
    if (!mergeable(second, id, preds)) {
      return false;
    }
    final Cfg.Terminator.Branch s = (Cfg.Terminator.Branch) nodes.get(second).terminator();
    final Cfg.Terminator merged;
    if (s.whenTrue() == b.whenTrue()) {
      merged =
          new Cfg.Terminator.Branch(or(b.condition(), s.condition()), b.whenTrue(), s.whenFalse());
    } else if (s.whenFalse() == b.whenTrue()) {
      merged =
          new Cfg.Terminator.Branch(
              or(b.condition(), Exprs.negate(s.condition())), b.whenTrue(), s.whenTrue());
    } else {
      return false;
    }
    nodes.put(id, new Node(node.statements(), merged));
    nodes.remove(second);
    return true;
  }
}
