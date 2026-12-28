package dev.rada.structure;

import dev.rada.core.RadaStructuringException;
import dev.rada.core.SourceLevel;
import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns a control-flow graph into structured statements. */
public final class Structurer {
  private static final Logger LOG = LoggerFactory.getLogger(Structurer.class);

  private Structurer() {}

  public static List<Stmt> structure(final MethodBody body, final SourceLevel level) {
    final FlowGraph graph = new FlowGraph(body.cfg());
    graph.threadJumps();
    if (level.supportsInstanceOfPatterns()) {
      graph.foldPatternBindings();
    }
    graph.mergeConditions();
    graph.foldPatternGuards();
    try {
      return new Emitter(graph, TryGroups.build(body.cfg())).run();
    } catch (final Emitter.Unstructured e) {
      if (!body.cfg().tryRanges().isEmpty()) {
        // A dispatch loop cannot express exception handlers, and dropping them would change the
        // behaviour silently, so the method is reported as failed instead.
        throw new RadaStructuringException(
            "Cannot structure a method with exception handlers: " + e.getMessage(), e);
      }
      LOG.debug("Falling back to a dispatch loop: {}", e.getMessage());
      return StateMachine.build(graph, body);
    }
  }
}
