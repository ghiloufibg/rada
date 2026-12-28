package dev.rada.structure;

import dev.rada.core.RadaStructuringException;
import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns a control-flow graph into structured statements. */
public final class Structurer {
  private static final Logger LOG = LoggerFactory.getLogger(Structurer.class);

  private Structurer() {}

  public static List<Stmt> structure(final MethodBody body) {
    if (!body.cfg().tryRanges().isEmpty()) {
      throw new RadaStructuringException("Exception handlers are not supported yet");
    }
    final FlowGraph graph = new FlowGraph(body.cfg());
    graph.threadJumps();
    graph.mergeConditions();
    try {
      return new Emitter(graph).run();
    } catch (final Emitter.Unstructured e) {
      LOG.debug("Falling back to a dispatch loop: {}", e.getMessage());
      return StateMachine.build(graph, body);
    }
  }
}
