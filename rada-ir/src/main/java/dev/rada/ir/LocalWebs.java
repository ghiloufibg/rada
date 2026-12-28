package dev.rada.ir;

import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits JVM local slots into the separate variables they hold over time. javac reuses one slot for
 * unrelated variables, so a slot is partitioned into webs: groups of assignments and reads that are
 * connected through reaching definitions.
 */
final class LocalWebs {
  /** webOfInsn is -1 for instructions that do not touch a local; parameterWebs maps slot to web. */
  record Result(int[] webOfInsn, Map<Integer, Integer> parameterWebs) {}

  private final List<Instruction> insns;
  private final Map<Label, Integer> labelIndex;
  private final int[] blockOf;
  private final List<Integer> starts;

  private final int[] parent;
  private final int[] insnDef;
  private final Map<Integer, BitSet> defsOfSlot = new HashMap<>();
  private final Map<Integer, Integer> parameterDef = new HashMap<>();
  private int defCount;

  private LocalWebs(
      final List<Instruction> insns,
      final Map<Label, Integer> labelIndex,
      final int[] blockOf,
      final List<Integer> starts) {
    this.insns = insns;
    this.labelIndex = labelIndex;
    this.blockOf = blockOf;
    this.starts = starts;
    this.insnDef = new int[insns.size()];
    this.parent = new int[insns.size() * 2 + 512];
  }

  static Result compute(
      final List<Instruction> insns,
      final Map<Label, Integer> labelIndex,
      final int[] blockOf,
      final List<Integer> starts,
      final List<ExceptionCatch> catches,
      final boolean isStatic,
      final MethodTypeDesc descriptor) {
    return new LocalWebs(insns, labelIndex, blockOf, starts).run(catches, isStatic, descriptor);
  }

  private Result run(
      final List<ExceptionCatch> catches, final boolean isStatic, final MethodTypeDesc descriptor) {
    int slot = 0;
    if (!isStatic) {
      newParameterDef(slot++);
    }
    for (int i = 0; i < descriptor.parameterCount(); i++) {
      newParameterDef(slot);
      slot += Types.isWide(descriptor.parameterType(i)) ? 2 : 1;
    }
    for (int i = 0; i < insns.size(); i++) {
      insnDef[i] = -1;
      final Instruction insn = insns.get(i);
      if (insn instanceof StoreInstruction s) {
        insnDef[i] = newDef(s.slot());
      } else if (insn instanceof IncrementInstruction inc) {
        insnDef[i] = newDef(inc.slot());
      }
    }

    final int blocks = starts.size();
    final BitSet[] in = new BitSet[blocks];
    final BitSet[] out = new BitSet[blocks];
    for (int b = 0; b < blocks; b++) {
      in[b] = new BitSet();
      out[b] = new BitSet();
    }
    final BitSet entry = new BitSet();
    parameterDef.values().forEach(entry::set);
    in[0].or(entry);

    final List<List<Integer>> successors = new ArrayList<>();
    for (int b = 0; b < blocks; b++) {
      successors.add(blockSuccessors(b));
    }
    final List<int[]> tryRanges = new ArrayList<>();
    for (final ExceptionCatch c : catches) {
      tryRanges.add(
          new int[] {
            labelIndex.get(c.tryStart()),
            labelIndex.get(c.tryEnd()),
            blockOfIndex(labelIndex.get(c.handler()))
          });
    }

    final Deque<Integer> work = new ArrayDeque<>();
    for (int b = 0; b < blocks; b++) {
      work.add(b);
    }
    while (!work.isEmpty()) {
      final int b = work.poll();
      final BitSet result = transfer(b, in[b], null);
      out[b] = result;
      for (final int s : successors.get(b)) {
        if (mergeInto(in[s], result)) {
          work.add(s);
        }
      }
      for (final int[] range : tryRanges) {
        if (rangesOverlap(b, range[0], range[1])) {
          final BitSet any = (BitSet) in[b].clone();
          any.or(result);
          if (mergeInto(in[range[2]], any)) {
            work.add(range[2]);
          }
        }
      }
    }

    for (int b = 0; b < blocks; b++) {
      transfer(b, in[b], this::union);
    }
    final int[] webOf = new int[insns.size()];
    for (int i = 0; i < webOf.length; i++) {
      webOf[i] = insnWeb[i] < 0 ? -1 : find(insnWeb[i]);
    }
    final Map<Integer, Integer> parameterWebs = new HashMap<>();
    parameterDef.forEach((s, d) -> parameterWebs.put(s, find(d)));
    return new Result(webOf, parameterWebs);
  }

  private int[] insnWeb;

  private interface UnionSink {
    void unite(int a, int b);
  }

  private void union(final int a, final int b) {
    final int ra = find(a);
    final int rb = find(b);
    if (ra != rb) {
      parent[ra] = rb;
    }
  }

  private int find(final int x) {
    int r = x;
    while (parent[r] != r) {
      parent[r] = parent[parent[r]];
      r = parent[r];
    }
    return r;
  }

  private static boolean mergeInto(final BitSet target, final BitSet source) {
    final BitSet before = (BitSet) target.clone();
    target.or(source);
    return !before.equals(target);
  }

  private int newDef(final int slot) {
    final int id = defCount++;
    ensureCapacity(id);
    parent[id] = id;
    defsOfSlot.computeIfAbsent(slot, k -> new BitSet()).set(id);
    return id;
  }

  private void newParameterDef(final int slot) {
    parameterDef.put(slot, newDef(slot));
  }

  private void ensureCapacity(final int id) {
    if (id >= parent.length) {
      throw new IllegalStateException("too many local definitions");
    }
  }

  private int blockOfIndex(final int insnIndex) {
    return blockOf[insnIndex];
  }

  private boolean rangesOverlap(final int block, final int from, final int to) {
    final int blockStart = starts.get(block);
    final int blockEnd = block + 1 < starts.size() ? starts.get(block + 1) : insns.size();
    return blockStart < to && blockEnd > from;
  }

  private List<Integer> blockSuccessors(final int b) {
    final int start = starts.get(b);
    final int end = b + 1 < starts.size() ? starts.get(b + 1) : insns.size();
    final List<Integer> result = new ArrayList<>();
    final Instruction last = insns.get(end - 1);
    final Opcode op = last.opcode();
    if (last instanceof BranchInstruction br) {
      result.add(blockOf[labelIndex.get(br.target())]);
      if (op != Opcode.GOTO && op != Opcode.GOTO_W && end < insns.size()) {
        result.add(blockOf[end]);
      }
    } else if (last instanceof TableSwitchInstruction ts) {
      result.add(blockOf[labelIndex.get(ts.defaultTarget())]);
      ts.cases().forEach(c -> result.add(blockOf[labelIndex.get(c.target())]));
    } else if (last instanceof LookupSwitchInstruction ls) {
      result.add(blockOf[labelIndex.get(ls.defaultTarget())]);
      ls.cases().forEach(c -> result.add(blockOf[labelIndex.get(c.target())]));
    } else if (!isTerminal(op) && end < insns.size()) {
      result.add(blockOf[end]);
    }
    return result;
  }

  private static boolean isTerminal(final Opcode op) {
    return switch (op) {
      case IRETURN, LRETURN, FRETURN, DRETURN, ARETURN, RETURN, ATHROW -> true;
      default -> false;
    };
  }

  /**
   * Applies the block to a definition set; when sink is given, links reads to their definitions.
   */
  private BitSet transfer(final int b, final BitSet in, final UnionSink sink) {
    final BitSet current = (BitSet) in.clone();
    if (sink != null && insnWeb == null) {
      insnWeb = new int[insns.size()];
      java.util.Arrays.fill(insnWeb, -1);
    }
    final int start = starts.get(b);
    final int end = b + 1 < starts.size() ? starts.get(b + 1) : insns.size();
    for (int i = start; i < end; i++) {
      final Instruction insn = insns.get(i);
      if (insn instanceof LoadInstruction l) {
        if (sink != null) {
          linkUse(current, l.slot(), i, sink);
        }
      } else if (insn instanceof StoreInstruction s) {
        kill(current, s.slot());
        current.set(insnDef[i]);
        if (sink != null) {
          insnWeb[i] = insnDef[i];
        }
      } else if (insn instanceof IncrementInstruction inc) {
        if (sink != null) {
          linkUse(current, inc.slot(), i, sink);
        }
        kill(current, inc.slot());
        current.set(insnDef[i]);
        if (sink != null) {
          sink.unite(insnDef[i], insnWeb[i] >= 0 ? insnWeb[i] : insnDef[i]);
          insnWeb[i] = insnDef[i];
        }
      }
    }
    return current;
  }

  private void linkUse(final BitSet current, final int slot, final int insn, final UnionSink sink) {
    final BitSet reaching = (BitSet) current.clone();
    reaching.and(defsOfSlot.getOrDefault(slot, new BitSet()));
    int first = -1;
    for (int d = reaching.nextSetBit(0); d >= 0; d = reaching.nextSetBit(d + 1)) {
      if (first < 0) {
        first = d;
      } else {
        sink.unite(first, d);
      }
    }
    if (first < 0) {
      first = newDef(slot);
    }
    insnWeb[insn] = first;
  }

  private void kill(final BitSet current, final int slot) {
    final BitSet all = defsOfSlot.get(slot);
    if (all != null) {
      current.andNot(all);
    }
  }
}
