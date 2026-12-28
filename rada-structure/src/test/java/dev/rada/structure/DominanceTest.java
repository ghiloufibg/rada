package dev.rada.structure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DominanceTest {
  /** 0 -> 1, 2; 1 -> 3; 2 -> 3. */
  private static final Map<Integer, List<Integer>> DIAMOND =
      Map.of(0, List.of(1, 2), 1, List.of(3), 2, List.of(3), 3, List.of());

  @Test
  void a_diamond_is_dominated_by_its_head_only() {
    final Dominance d = new Dominance(0, DIAMOND);
    assertThat(d.idom(3)).isZero();
    assertThat(d.dominates(0, 3)).isTrue();
    assertThat(d.dominates(1, 3)).isFalse();
    assertThat(d.dominates(3, 3)).isTrue();
  }

  @Test
  void a_loop_header_dominates_its_body_and_the_back_edge_targets_it() {
    final Map<Integer, List<Integer>> loop =
        Map.of(0, List.of(1), 1, List.of(2, 3), 2, List.of(1), 3, List.of());
    final Dominance d = new Dominance(0, loop);
    assertThat(d.dominates(1, 2)).isTrue();
    assertThat(d.dominates(2, 1)).isFalse();
    assertThat(d.idom(3)).isEqualTo(1);
  }

  @Test
  void nodes_that_cannot_be_reached_are_reported_as_unreachable() {
    final Map<Integer, List<Integer>> graph = Map.of(0, List.of(1), 1, List.of(), 5, List.of(1));
    final Dominance d = new Dominance(0, graph);
    assertThat(d.reachable(1)).isTrue();
    assertThat(d.reachable(5)).isFalse();
    assertThat(d.dominates(5, 1)).isFalse();
  }

  @Test
  void a_cycle_with_two_entries_has_no_dominating_header() {
    final Map<Integer, List<Integer>> irreducible =
        Map.of(0, List.of(1, 2), 1, List.of(2, 3), 2, List.of(1, 3), 3, List.of());
    final Dominance d = new Dominance(0, irreducible);
    assertThat(d.dominates(1, 2)).isFalse();
    assertThat(d.dominates(2, 1)).isFalse();
  }

  @Test
  void reverse_post_order_visits_a_node_before_its_successors_on_acyclic_paths() {
    final List<Integer> order = Dominance.reversePostOrder(0, DIAMOND);
    assertThat(order.get(0)).isZero();
    assertThat(order.indexOf(3)).isGreaterThan(order.indexOf(1));
    assertThat(order.indexOf(3)).isGreaterThan(order.indexOf(2));
  }
}
