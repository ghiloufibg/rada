package dev.rada.structure;

import dev.rada.core.RadaStructuringException;
import dev.rada.ir.Cfg;
import dev.rada.ir.Expr;
import dev.rada.ir.Exprs;
import dev.rada.ir.Stmt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Rebuilds structured statements from a reducible flow graph. Ifs use the immediate post-dominator
 * as the join point, loops come from natural loops, and exits that leave a construct become
 * break/continue, labelled when they cross more than one construct.
 */
final class Emitter {
  /** Thrown when the graph needs a shape this emitter does not recover. */
  static final class Unstructured extends RadaStructuringException {
    Unstructured(final String message) {
      super(message);
    }
  }

  private static final int EXIT = -1;
  private static final int MAX_INLINED_TERMINAL = 4;

  private record LoopInfo(Set<Integer> body, Set<Integer> latches) {}

  private static final class Scope {
    final boolean loop;
    final int continueTarget;
    final int breakTarget;
    final Set<Integer> body;
    String label;
    boolean continueUsed;

    Scope(
        final boolean loop,
        final int continueTarget,
        final int breakTarget,
        final Set<Integer> body) {
      this.loop = loop;
      this.continueTarget = continueTarget;
      this.breakTarget = breakTarget;
      this.body = body;
    }
  }

  private final FlowGraph graph;
  private final Dominance dominance;
  private final Map<Integer, Integer> ipdom;
  private final Map<Integer, LoopInfo> loops = new HashMap<>();
  private final Set<Integer> done = new HashSet<>();
  private final Deque<Scope> scopes = new ArrayDeque<>();
  private final Map<Integer, List<Integer>> predecessors;
  private final List<TryGroups.Group> groups;
  private final Set<TryGroups.Group> startedTries = new HashSet<>();
  private int labelCounter;

  Emitter(final FlowGraph graph, final List<TryGroups.Group> groups) {
    this.groups = groups;
    this.graph = graph;
    this.dominance = new Dominance(graph.entry(), withHandlerEdges(graph, groups));
    this.predecessors = graph.predecessors();
    findLoops();
    this.ipdom = postDominators();
  }

  List<Stmt> run() {
    final List<Stmt> out = new ArrayList<>();
    emitFrom(graph.entry(), EXIT, out);
    for (final int id : graph.nodes().keySet()) {
      if (!done.contains(id)) {
        throw new Unstructured("Block " + id + " was not reached by the structuring");
      }
    }
    return out;
  }

  private void findLoops() {
    final Map<Integer, List<Integer>> successors = graph.successors();
    final Map<Integer, Set<Integer>> latchesByHeader = new LinkedHashMap<>();
    for (final Map.Entry<Integer, List<Integer>> e : successors.entrySet()) {
      for (final int target : e.getValue()) {
        if (dominance.dominates(target, e.getKey())) {
          latchesByHeader.computeIfAbsent(target, k -> new TreeSet<>()).add(e.getKey());
        } else if (dominance.rank(target) <= dominance.rank(e.getKey())
            && isRetreating(e.getKey(), target)) {
          throw new Unstructured("Irreducible control flow at block " + target);
        }
      }
    }
    for (final Map.Entry<Integer, Set<Integer>> e : latchesByHeader.entrySet()) {
      final int header = e.getKey();
      final Set<Integer> body = new TreeSet<>();
      body.add(header);
      final Deque<Integer> work = new ArrayDeque<>(e.getValue());
      while (!work.isEmpty()) {
        final int n = work.pop();
        if (body.add(n)) {
          work.addAll(predecessors.get(n));
        }
      }
      loops.put(header, new LoopInfo(body, e.getValue()));
    }
  }

  private boolean isRetreating(final int from, final int to) {
    return dominance.rank(to) <= dominance.rank(from);
  }

  private Map<Integer, Integer> postDominators() {
    final Map<Integer, List<Integer>> reversed = new HashMap<>();
    reversed.put(EXIT, new ArrayList<>());
    graph.nodes().keySet().forEach(id -> reversed.put(id, new ArrayList<>()));
    graph
        .nodes()
        .forEach(
            (id, n) -> {
              if (n.terminator().successors().isEmpty()) {
                reversed.get(EXIT).add(id);
              }
              for (final int s : n.terminator().successors()) {
                reversed.get(s).add(id);
              }
            });
    while (true) {
      final Set<Integer> reached = new HashSet<>(Dominance.reversePostOrder(EXIT, reversed));
      final List<Integer> unreached =
          graph.nodes().keySet().stream().filter(id -> !reached.contains(id)).toList();
      if (unreached.isEmpty()) {
        break;
      }
      int latest = unreached.get(0);
      for (final int id : unreached) {
        if (dominance.rank(id) > dominance.rank(latest)) {
          latest = id;
        }
      }
      reversed.get(EXIT).add(latest);
    }
    final Dominance post = new Dominance(EXIT, reversed);
    final Map<Integer, Integer> result = new HashMap<>();
    for (final int id : graph.nodes().keySet()) {
      result.put(id, post.idom(id));
    }
    return result;
  }

  // ---------------------------------------------------------------------------------------------

  private List<Stmt> region(final int start, final int follow) {
    final List<Stmt> out = new ArrayList<>();
    emitFrom(start, follow, out);
    return out;
  }

  private void emitFrom(final int start, final int follow, final List<Stmt> out) {
    int b = start;
    while (b != EXIT) {
      if (b == follow) {
        return;
      }
      final Stmt jump = jumpTo(b);
      if (jump != null) {
        out.add(jump);
        return;
      }
      if (done.contains(b)) {
        inlineTerminal(b, out);
        return;
      }
      b = emitOne(b, follow, out);
    }
  }

  /** Handlers are reached by exceptions, not by edges; dominance needs them hanging off the try. */
  private static Map<Integer, List<Integer>> withHandlerEdges(
      final FlowGraph graph, final List<TryGroups.Group> groups) {
    final Map<Integer, List<Integer>> edges = new LinkedHashMap<>();
    graph.successors().forEach((k, v) -> edges.put(k, new ArrayList<>(v)));
    for (final TryGroups.Group g : groups) {
      for (final int handler : g.handlers()) {
        edges.get(g.startBlock()).add(handler);
      }
    }
    return edges;
  }

  private int emitOne(final int b, final int follow, final List<Stmt> out) {
    if (loops.containsKey(b)) {
      return emitLoop(b, out);
    }
    for (final TryGroups.Group g : groups) {
      if (g.startBlock() == b && startedTries.add(g)) {
        return emitTry(g, follow, out);
      }
    }
    done.add(b);
    final FlowGraph.Node node = graph.node(b);
    out.addAll(node.statements());
    return emitTerminator(b, node.terminator(), follow, out);
  }

  private int emitTry(final TryGroups.Group group, final int follow, final List<Stmt> out) {
    final int own = tryExit(group);
    final int after = own != EXIT ? own : follow;
    final List<Stmt> body = region(group.startBlock(), after);
    final List<Stmt.CatchClause> clauses = new ArrayList<>();
    for (final TryGroups.Catch c : group.catches()) {
      clauses.add(new Stmt.CatchClause(c.types(), c.variable(), region(c.handlerBlock(), after)));
    }
    List<Stmt> finallyBlock = null;
    if (group.finallyHandler() >= 0) {
      finallyBlock = new ArrayList<>(region(group.finallyHandler(), EXIT));
      final int last = finallyBlock.size() - 1;
      if (last >= 0
          && finallyBlock.get(last) instanceof Stmt.Throw t
          && t.value() instanceof Expr.Var v
          && v.variable().equals(group.finallyVariable())) {
        finallyBlock.remove(last);
      }
    }
    out.add(
        new Stmt.Try(
            List.of(),
            body,
            clauses,
            finallyBlock == null || finallyBlock.isEmpty() ? null : finallyBlock));
    return after;
  }

  /**
   * Where the try statement completes normally. javac lays out the body, then the handlers, then
   * the code after: the body and every handler but the last end with a jump over what follows. When
   * nothing jumps there, the statement never completes normally except through the last handler,
   * and whatever follows it can equivalently sit inside that handler.
   */
  private int tryExit(final TryGroups.Group group) {
    final Set<Integer> handlers = new HashSet<>(group.handlers());
    final int lastHandler = Collections.max(group.handlers());
    int best = Integer.MAX_VALUE;
    for (final Map.Entry<Integer, FlowGraph.Node> e : graph.nodes().entrySet()) {
      if (e.getKey() < group.startBlock() || e.getKey() >= lastHandler) {
        continue;
      }
      for (final int s : e.getValue().terminator().successors()) {
        if (s >= lastHandler && !handlers.contains(s) && !isJumpTarget(s) && !done.contains(s)) {
          best = Math.min(best, s);
        }
      }
    }
    if (best != Integer.MAX_VALUE) {
      return best;
    }
    // The body never completes normally (it returns or throws); code after the statement is then
    // reached through a handler, and it is the first join block that handler flows into.
    for (final TryGroups.Catch c : group.catches()) {
      if (c.types().contains(java.lang.constant.ConstantDescs.CD_Throwable)) {
        continue;
      }
      int current = c.handlerBlock();
      final Set<Integer> seen = new HashSet<>();
      while (seen.add(current)) {
        final FlowGraph.Node node = graph.node(current);
        if (!(node.terminator() instanceof Cfg.Terminator.Goto g)) {
          break;
        }
        current = g.target();
        if (predecessors.get(current).size() > 1
            && !handlers.contains(current)
            && !done.contains(current)
            && !startsOrHandlesAnotherTry(current)) {
          return current;
        }
      }
    }
    return EXIT;
  }

  private boolean startsOrHandlesAnotherTry(final int block) {
    return groups.stream().anyMatch(g -> g.startBlock() == block || g.handlers().contains(block));
  }

  private boolean isJumpTarget(final int target) {
    for (final Scope s : scopes) {
      if ((s.loop && s.continueTarget == target) || s.breakTarget == target) {
        return true;
      }
    }
    return false;
  }

  private int emitTerminator(
      final int b, final Cfg.Terminator terminator, final int follow, final List<Stmt> out) {
    return switch (terminator) {
      case Cfg.Terminator.End e -> EXIT;
      case Cfg.Terminator.Goto g -> g.target();
      case Cfg.Terminator.Branch br -> emitBranch(b, br, follow, out);
      case Cfg.Terminator.Switch sw -> emitSwitch(b, sw, follow, out);
    };
  }

  /**
   * A tail that several paths reach and that only returns or throws is copied to each of them: a
   * chain of blocks joined by plain jumps, ending in a block that leaves the method.
   */
  private void inlineTerminal(final int b, final List<Stmt> out) {
    final List<Stmt> copy = new ArrayList<>();
    int current = b;
    final Set<Integer> seen = new HashSet<>();
    while (seen.add(current)) {
      final FlowGraph.Node node = graph.node(current);
      copy.addAll(node.statements());
      if (node.terminator() instanceof Cfg.Terminator.End) {
        if (copy.size() <= MAX_INLINED_TERMINAL) {
          out.addAll(copy);
          return;
        }
        break;
      }
      if (!(node.terminator() instanceof Cfg.Terminator.Goto g)
          || copy.size() > MAX_INLINED_TERMINAL) {
        break;
      }
      current = g.target();
    }
    throw new Unstructured("Block " + b + " is reached from several places that cannot be joined");
  }

  private Stmt jumpTo(final int target) {
    boolean first = true;
    boolean sawLoop = false;
    for (final Scope s : scopes) {
      if (s.loop && s.continueTarget == target) {
        s.continueUsed = true;
        return new Stmt.Continue(sawLoop ? label(s) : null);
      }
      if (s.breakTarget == target) {
        return new Stmt.Break(first ? null : label(s));
      }
      first = false;
      sawLoop |= s.loop;
    }
    return null;
  }

  private String label(final Scope s) {
    if (s.label == null) {
      s.label = "label" + (++labelCounter);
    }
    return s.label;
  }

  private static Stmt wrapLabel(final Scope s, final Stmt statement) {
    return s.label == null ? statement : new Stmt.Labeled(s.label, List.of(statement));
  }

  private Scope innermostLoop() {
    for (final Scope s : scopes) {
      if (s.loop) {
        return s;
      }
    }
    return null;
  }

  /**
   * When arms that return or throw make the exit the post-dominator, the code both remaining arms
   * continue with is still the join: the earliest block reachable from both, inside the current
   * loop, that is not already emitted and not a jump target.
   */
  private int commonSuccessor(final int first, final int second) {
    final Set<Integer> fromFirst = reachable(first);
    final Set<Integer> fromSecond = reachable(second);
    final Scope loop = innermostLoop();
    int best = EXIT;
    for (final int n : fromFirst) {
      if (!fromSecond.contains(n)
          || done.contains(n)
          || isJumpTarget(n)
          || (loop != null && !loop.body.contains(n))) {
        continue;
      }
      if (best == EXIT || dominance.rank(n) < dominance.rank(best)) {
        best = n;
      }
    }
    return best;
  }

  private Set<Integer> reachable(final int start) {
    final Set<Integer> seen = new HashSet<>();
    final Deque<Integer> work = new ArrayDeque<>();
    work.push(start);
    while (!work.isEmpty()) {
      final int n = work.pop();
      if (!seen.add(n)) {
        continue;
      }
      if (n != start && isJumpTarget(n)) {
        // a jump target (loop header, loop exit) ends the path: going on would wrap around the loop
        continue;
      }
      final FlowGraph.Node node = graph.node(n);
      if (node != null) {
        node.terminator().successors().forEach(work::push);
        for (final TryGroups.Group g : groups) {
          if (g.startBlock() == n) {
            g.handlers().forEach(work::push);
          }
        }
      }
    }
    return seen;
  }

  private int mergePoint(final int b) {
    final int m = ipdom.get(b);
    if (m == EXIT) {
      return EXIT;
    }
    final Scope loop = innermostLoop();
    if (loop != null && !loop.body.contains(m)) {
      return EXIT;
    }
    return m;
  }

  // ---------------------------------------------------------------------------------------------

  private int emitBranch(
      final int b, final Cfg.Terminator.Branch br, final int follow, final List<Stmt> out) {
    int merge = mergePoint(b);
    if (merge == EXIT) {
      merge = commonSuccessor(br.whenTrue(), br.whenFalse());
    }
    final int whenTrue = br.whenTrue();
    final int whenFalse = br.whenFalse();
    if (merge != EXIT && merge == whenFalse) {
      out.add(new Stmt.If(br.condition(), region(whenTrue, merge), List.of()));
      return merge;
    }
    if (merge != EXIT && merge == whenTrue) {
      out.add(new Stmt.If(Exprs.negate(br.condition()), region(whenFalse, merge), List.of()));
      return merge;
    }
    if (merge != EXIT) {
      final List<Stmt> thenPart = region(whenTrue, merge);
      final List<Stmt> elsePart = region(whenFalse, merge);
      out.add(new Stmt.If(br.condition(), thenPart, elsePart));
      return merge;
    }
    final List<Stmt> thenPart = region(whenTrue, follow);
    final List<Stmt> elsePart = region(whenFalse, follow);
    final boolean thenDiverges = Divergence.always(thenPart);
    final boolean elseDiverges = Divergence.always(elsePart);
    if (thenDiverges && elseDiverges) {
      // Keep the arm that ends in `continue` as the fall-through: the cleanup pass then drops it.
      final boolean continueDecides = endsWithContinue(thenPart) != endsWithContinue(elsePart);
      final boolean flattenThen =
          continueDecides
              ? endsWithContinue(thenPart)
              : statementCount(thenPart) > statementCount(elsePart);
      emitGuard(br, thenPart, elsePart, flattenThen, out);
    } else if (thenDiverges) {
      emitGuard(br, thenPart, elsePart, false, out);
    } else if (elseDiverges) {
      emitGuard(br, thenPart, elsePart, true, out);
    } else {
      out.add(new Stmt.If(br.condition(), thenPart, elsePart));
    }
    return EXIT;
  }

  /** Emits `if (c) { guarded }` followed by the remaining arm. */
  private void emitGuard(
      final Cfg.Terminator.Branch br,
      final List<Stmt> thenPart,
      final List<Stmt> elsePart,
      final boolean flattenThen,
      final List<Stmt> out) {
    if (flattenThen) {
      out.add(new Stmt.If(Exprs.negate(br.condition()), elsePart, List.of()));
      out.addAll(thenPart);
    } else {
      out.add(new Stmt.If(br.condition(), thenPart, List.of()));
      out.addAll(elsePart);
    }
  }

  private static int statementCount(final List<Stmt> part) {
    final int[] count = {0};
    dev.rada.ir.Stmts.forEachStatement(part, s -> count[0]++);
    return count[0];
  }

  private static boolean endsWithContinue(final List<Stmt> part) {
    return !part.isEmpty() && part.get(part.size() - 1) instanceof Stmt.Continue;
  }

  private int emitSwitch(
      final int b,
      final Cfg.Terminator.Switch sw,
      final int enclosingFollow,
      final List<Stmt> out) {
    final int merge = mergePoint(b);
    final Map<Integer, List<Integer>> keysByTarget = new LinkedHashMap<>();
    for (int i = 0; i < sw.keys().size(); i++) {
      keysByTarget
          .computeIfAbsent(sw.targets().get(i), k -> new ArrayList<>())
          .add(sw.keys().get(i));
    }
    final TreeSet<Integer> bodies = new TreeSet<>(keysByTarget.keySet());
    bodies.add(sw.defaultTarget());
    bodies.remove(merge);

    final Scope scope = new Scope(false, EXIT, merge, Set.of());
    scopes.push(scope);
    final List<Stmt.SwitchCase> cases = new ArrayList<>();
    final List<Integer> order = new ArrayList<>(bodies);
    for (int i = 0; i < order.size(); i++) {
      final int target = order.get(i);
      final int follow =
          i + 1 < order.size() ? order.get(i + 1) : merge != EXIT ? merge : enclosingFollow;
      final List<Expr> labels = new ArrayList<>();
      for (final int key : keysByTarget.getOrDefault(target, List.of())) {
        labels.add(caseLabel(sw.selector(), key));
      }
      cases.add(new Stmt.SwitchCase(labels, target == sw.defaultTarget(), region(target, follow)));
    }
    final List<Expr> toMerge = new ArrayList<>();
    for (final int key : keysByTarget.getOrDefault(merge, List.of())) {
      toMerge.add(caseLabel(sw.selector(), key));
    }
    if (!toMerge.isEmpty()) {
      cases.add(new Stmt.SwitchCase(toMerge, false, List.of(new Stmt.Break(null))));
    }
    scopes.pop();
    out.add(wrapLabel(scope, new Stmt.Switch(sw.selector(), cases)));
    return merge;
  }

  private static Expr caseLabel(final Expr selector, final int key) {
    return Exprs.coerce(Exprs.intLiteral(key), selector.type(), false);
  }

  // ---------------------------------------------------------------------------------------------

  private int emitLoop(final int header, final List<Stmt> out) {
    final LoopInfo loop = loops.get(header);
    final FlowGraph.Node head = graph.node(header);
    done.add(header);

    if (head.terminator() instanceof Cfg.Terminator.Branch br) {
      final boolean trueInside = loop.body().contains(br.whenTrue());
      final boolean falseInside = loop.body().contains(br.whenFalse());
      final int bodyEntry = trueInside ? br.whenTrue() : br.whenFalse();
      if (trueInside != falseInside && bodyEntry != header) {
        final int exit = trueInside ? br.whenFalse() : br.whenTrue();
        final Expr condition = trueInside ? br.condition() : Exprs.negate(br.condition());
        return emitWhile(header, head, loop, condition, bodyEntry, exit, out);
      }
    }
    final Integer doWhileLatch = doWhileLatch(header, loop);
    if (doWhileLatch != null) {
      return emitDoWhile(header, loop, doWhileLatch, out);
    }
    return emitInfinite(header, head, loop, out);
  }

  private int emitWhile(
      final int header,
      final FlowGraph.Node head,
      final LoopInfo loop,
      final Expr condition,
      final int bodyEntry,
      final int exit,
      final List<Stmt> out) {
    int continueTarget = header;
    List<Stmt> update = List.of();
    if (loop.latches().size() == 1 && head.statements().isEmpty()) {
      final int latch = loop.latches().iterator().next();
      final FlowGraph.Node latchNode = graph.node(latch);
      if (latch != header
          && predecessors.get(latch).size() > 1
          && !latchNode.statements().isEmpty()
          && latchNode.terminator() instanceof Cfg.Terminator.Goto g
          && g.target() == header) {
        continueTarget = latch;
        update = latchNode.statements();
      }
    }
    final Scope scope = new Scope(true, continueTarget, exit, loop.body());
    scopes.push(scope);
    final List<Stmt> body = new ArrayList<>();
    if (!head.statements().isEmpty()) {
      body.addAll(head.statements());
      body.add(new Stmt.If(Exprs.negate(condition), List.of(new Stmt.Break(null)), List.of()));
    }
    emitFrom(bodyEntry, continueTarget, body);
    scopes.pop();
    final Stmt loopStmt;
    if (head.statements().isEmpty()) {
      if (continueTarget != header) {
        done.add(continueTarget);
        if (scope.continueUsed) {
          loopStmt = new Stmt.For(List.of(), condition, update, body);
        } else {
          body.addAll(update);
          loopStmt = new Stmt.While(condition, body);
        }
      } else {
        loopStmt = new Stmt.While(condition, body);
      }
    } else {
      loopStmt = new Stmt.While(new Expr.Literal(true, dev.rada.ir.Types.BOOLEAN), body);
    }
    out.add(wrapLabel(scope, loopStmt));
    return exit;
  }

  /** A latch ending in a conditional jump back to the header with the other edge leaving. */
  private Integer doWhileLatch(final int header, final LoopInfo loop) {
    if (loop.latches().size() != 1) {
      return null;
    }
    final int latch = loop.latches().iterator().next();
    if (graph.node(latch).terminator() instanceof Cfg.Terminator.Branch br) {
      final boolean backIsTrue = br.whenTrue() == header;
      final boolean backIsFalse = br.whenFalse() == header;
      final int other = backIsTrue ? br.whenFalse() : br.whenTrue();
      if ((backIsTrue ^ backIsFalse) && !loop.body().contains(other)) {
        return latch;
      }
    }
    return null;
  }

  private int emitDoWhile(
      final int header, final LoopInfo loop, final int latch, final List<Stmt> out) {
    final Cfg.Terminator.Branch br = (Cfg.Terminator.Branch) graph.node(latch).terminator();
    final boolean backIsTrue = br.whenTrue() == header;
    final Expr condition = backIsTrue ? br.condition() : Exprs.negate(br.condition());
    final int exit = backIsTrue ? br.whenFalse() : br.whenTrue();
    final Scope scope = new Scope(true, latch, exit, loop.body());
    scopes.push(scope);
    final List<Stmt> body = new ArrayList<>();
    if (latch == header) {
      body.addAll(graph.node(header).statements());
    } else {
      body.addAll(graph.node(header).statements());
      final int next = emitTerminator(header, graph.node(header).terminator(), latch, body);
      emitFrom(next, latch, body);
      done.add(latch);
      body.addAll(graph.node(latch).statements());
    }
    scopes.pop();
    out.add(wrapLabel(scope, new Stmt.DoWhile(body, condition)));
    return exit;
  }

  private int emitInfinite(
      final int header, final FlowGraph.Node head, final LoopInfo loop, final List<Stmt> out) {
    final Map<Integer, Integer> exitCounts = new LinkedHashMap<>();
    for (final int n : loop.body()) {
      for (final int s : graph.node(n).terminator().successors()) {
        if (!loop.body().contains(s)) {
          exitCounts.merge(s, 1, Integer::sum);
        }
      }
    }
    int follow = EXIT;
    int best = 0;
    for (final Map.Entry<Integer, Integer> e : exitCounts.entrySet()) {
      final boolean terminal = graph.node(e.getKey()).terminator() instanceof Cfg.Terminator.End;
      final int score = e.getValue() * 2 + (terminal ? 0 : 1);
      if (score > best) {
        best = score;
        follow = e.getKey();
      }
    }
    final Scope scope = new Scope(true, header, follow, loop.body());
    scopes.push(scope);
    final List<Stmt> body = new ArrayList<>(head.statements());
    final int next = emitTerminator(header, head.terminator(), header, body);
    emitFrom(next, header, body);
    scopes.pop();
    out.add(
        wrapLabel(scope, new Stmt.While(new Expr.Literal(true, dev.rada.ir.Types.BOOLEAN), body)));
    return follow;
  }
}
