package dev.rada.structure;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Immediate dominators by the iterative algorithm of Cooper, Harvey and Kennedy. */
final class Dominance {
  private final Map<Integer, Integer> idom = new HashMap<>();
  private final Map<Integer, Integer> order = new HashMap<>();
  private final List<Integer> reversePostOrder;

  /** Computes dominators of every node reachable from entry. */
  Dominance(final int entry, final Map<Integer, List<Integer>> successors) {
    this.reversePostOrder = reversePostOrder(entry, successors);
    for (int i = 0; i < reversePostOrder.size(); i++) {
      order.put(reversePostOrder.get(i), i);
    }
    final Map<Integer, List<Integer>> predecessors = new HashMap<>();
    for (final int n : reversePostOrder) {
      predecessors.computeIfAbsent(n, k -> new ArrayList<>());
      for (final int s : successors.getOrDefault(n, List.of())) {
        predecessors.computeIfAbsent(s, k -> new ArrayList<>()).add(n);
      }
    }
    idom.put(entry, entry);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (final int n : reversePostOrder) {
        if (n == entry) {
          continue;
        }
        Integer candidate = null;
        for (final int p : predecessors.get(n)) {
          if (!idom.containsKey(p)) {
            continue;
          }
          candidate = candidate == null ? p : intersect(p, candidate);
        }
        if (candidate != null && !candidate.equals(idom.get(n))) {
          idom.put(n, candidate);
          changed = true;
        }
      }
    }
  }

  private int intersect(final int a, final int b) {
    int x = a;
    int y = b;
    while (x != y) {
      while (order.get(x) > order.get(y)) {
        x = idom.get(x);
      }
      while (order.get(y) > order.get(x)) {
        y = idom.get(y);
      }
    }
    return x;
  }

  boolean reachable(final int node) {
    return order.containsKey(node);
  }

  /** Immediate dominator, or the node itself for the entry. */
  int idom(final int node) {
    return idom.get(node);
  }

  boolean dominates(final int a, final int b) {
    if (!order.containsKey(a) || !order.containsKey(b)) {
      return false;
    }
    int x = b;
    while (true) {
      if (x == a) {
        return true;
      }
      final int next = idom.get(x);
      if (next == x) {
        return false;
      }
      x = next;
    }
  }

  List<Integer> reversePostOrder() {
    return reversePostOrder;
  }

  int rank(final int node) {
    return order.get(node);
  }

  static List<Integer> reversePostOrder(
      final int entry, final Map<Integer, List<Integer>> successors) {
    final List<Integer> post = new ArrayList<>();
    final Set<Integer> seen = new HashSet<>();
    final Deque<int[]> stack = new ArrayDeque<>();
    stack.push(new int[] {entry, 0});
    seen.add(entry);
    while (!stack.isEmpty()) {
      final int[] frame = stack.peek();
      final List<Integer> next = successors.getOrDefault(frame[0], List.of());
      if (frame[1] < next.size()) {
        final int s = next.get(frame[1]++);
        if (seen.add(s)) {
          stack.push(new int[] {s, 0});
        }
      } else {
        post.add(frame[0]);
        stack.pop();
      }
    }
    Collections.reverse(post);
    return post;
  }
}
