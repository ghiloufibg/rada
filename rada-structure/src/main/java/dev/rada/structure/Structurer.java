package dev.rada.structure;

import dev.rada.core.RadaStructuringException;
import dev.rada.ir.Cfg;
import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Turns a control-flow graph into structured statements. */
public final class Structurer {
  private Structurer() {}

  public static List<Stmt> structure(final MethodBody body) {
    final Cfg cfg = body.cfg();
    final List<Stmt> result = new ArrayList<>();
    final Set<Integer> visited = new HashSet<>();
    int current = cfg.entry();
    while (true) {
      if (!visited.add(current)) {
        throw new RadaStructuringException("Loop in control flow is not supported yet");
      }
      final Cfg.Block block = cfg.block(current);
      result.addAll(block.statements());
      switch (block.terminator()) {
        case Cfg.Terminator.End e -> {
          return result;
        }
        case Cfg.Terminator.Goto g -> current = g.target();
        default ->
            throw new RadaStructuringException("Branching control flow is not supported yet");
      }
    }
  }
}
