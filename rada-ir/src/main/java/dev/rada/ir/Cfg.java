package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.util.List;

/** Control-flow graph whose blocks already hold stack-free statements. */
public record Cfg(List<Block> blocks, int entry, List<TryRange> tryRanges) {
  public Cfg {
    blocks = List.copyOf(blocks);
    tryRanges = List.copyOf(tryRanges);
  }

  public Block block(final int id) {
    return blocks.get(id);
  }

  public sealed interface Terminator {
    List<Integer> successors();

    /** Ends with a return or throw statement; no successors. */
    record End() implements Terminator {
      @Override
      public List<Integer> successors() {
        return List.of();
      }
    }

    record Goto(int target) implements Terminator {
      @Override
      public List<Integer> successors() {
        return List.of(target);
      }
    }

    record Branch(Expr condition, int whenTrue, int whenFalse) implements Terminator {
      @Override
      public List<Integer> successors() {
        return List.of(whenTrue, whenFalse);
      }
    }

    /** keys.get(i) jumps to targets.get(i). */
    record Switch(Expr selector, List<Integer> keys, List<Integer> targets, int defaultTarget)
        implements Terminator {
      public Switch {
        keys = List.copyOf(keys);
        targets = List.copyOf(targets);
      }

      @Override
      public List<Integer> successors() {
        final var all = new java.util.ArrayList<>(targets);
        all.add(defaultTarget);
        return all.stream().distinct().toList();
      }
    }
  }

  /** firstInsn..endInsn is the instruction index range covered by the block. */
  public record Block(
      int id, int firstInsn, int endInsn, List<Stmt> statements, Terminator terminator) {
    public Block {
      statements = List.copyOf(statements);
    }

    public Block withStatements(final List<Stmt> newStatements) {
      return new Block(id, firstInsn, endInsn, newStatements, terminator);
    }
  }

  /**
   * Protected instruction range [startInsn, endInsn) with its handler block; catchType null = any.
   */
  public record TryRange(
      int startInsn,
      int endInsn,
      int handlerBlock,
      ClassDesc catchType,
      Variable exceptionVariable) {}
}
