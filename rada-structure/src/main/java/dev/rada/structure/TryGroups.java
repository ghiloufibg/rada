package dev.rada.structure;

import dev.rada.ir.Cfg;
import dev.rada.ir.Variable;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reassembles try statements from the exception table. The table has one entry per protected range
 * and catch type, and javac splits ranges around the inlined copies of a finally block, so entries
 * are grouped by the start and first end of their protected region.
 */
final class TryGroups {
  record Catch(int handlerBlock, List<ClassDesc> types, Variable variable) {}

  /** finallyHandler is -1 when the statement has no finally block or synchronized lock. */
  record Group(
      int startBlock,
      int firstEnd,
      List<Catch> catches,
      int finallyHandler,
      Variable finallyVariable) {
    List<Integer> handlers() {
      final List<Integer> all = new ArrayList<>();
      catches.forEach(c -> all.add(c.handlerBlock()));
      if (finallyHandler >= 0) {
        all.add(finallyHandler);
      }
      return all;
    }
  }

  private TryGroups() {}

  static List<Group> build(final Cfg cfg) {
    final Map<Integer, Integer> blockByFirstInsn = new LinkedHashMap<>();
    cfg.blocks().forEach(b -> blockByFirstInsn.put(b.firstInsn(), b.id()));

    final Map<List<Object>, List<Cfg.TryRange>> typed = new LinkedHashMap<>();
    final Map<Integer, List<Cfg.TryRange>> any = new LinkedHashMap<>();
    for (final Cfg.TryRange r : cfg.tryRanges()) {
      if (r.catchType() == null) {
        any.computeIfAbsent(r.handlerBlock(), k -> new ArrayList<>()).add(r);
      } else {
        typed
            .computeIfAbsent(List.of(r.handlerBlock(), r.catchType()), k -> new ArrayList<>())
            .add(r);
      }
    }

    record Key(int start, int firstEnd) {}
    final Map<Key, List<Catch>> catchesByKey = new LinkedHashMap<>();
    final Map<Key, int[]> finallyByKey = new LinkedHashMap<>();
    final Map<Key, Variable> finallyVariables = new LinkedHashMap<>();

    for (final List<Cfg.TryRange> pieces : typed.values()) {
      final Cfg.TryRange first =
          pieces.stream().min(Comparator.comparingInt(Cfg.TryRange::startInsn)).get();
      final Key key = new Key(first.startInsn(), first.endInsn());
      final List<Catch> list = catchesByKey.computeIfAbsent(key, k -> new ArrayList<>());
      final var existing =
          list.stream().filter(c -> c.handlerBlock() == first.handlerBlock()).findFirst();
      if (existing.isPresent()) {
        existing.get().types().add(first.catchType());
      } else {
        list.add(
            new Catch(
                first.handlerBlock(),
                new ArrayList<>(List.of(first.catchType())),
                first.exceptionVariable()));
      }
    }
    for (final List<Cfg.TryRange> pieces : any.values()) {
      final Cfg.TryRange first =
          pieces.stream().min(Comparator.comparingInt(Cfg.TryRange::startInsn)).get();
      final Key key = new Key(first.startInsn(), first.endInsn());
      finallyByKey.put(key, new int[] {first.handlerBlock()});
      finallyVariables.put(key, first.exceptionVariable());
    }

    final List<Key> keys = new ArrayList<>(catchesByKey.keySet());
    finallyByKey.keySet().stream().filter(k -> !keys.contains(k)).forEach(keys::add);

    final List<Group> groups = new ArrayList<>();
    for (final Key key : keys) {
      final Integer startBlock = blockByFirstInsn.get(key.start());
      if (startBlock == null) {
        continue;
      }
      final List<Catch> catches = new ArrayList<>(catchesByKey.getOrDefault(key, List.of()));
      catches.sort(Comparator.comparingInt(Catch::handlerBlock));
      final int[] fin = finallyByKey.get(key);
      groups.add(
          new Group(
              startBlock,
              key.firstEnd(),
              catches,
              fin == null ? -1 : fin[0],
              finallyVariables.get(key)));
    }
    groups.sort(
        Comparator.comparingInt(Group::startBlock)
            .thenComparing(Comparator.comparingInt(Group::firstEnd).reversed()));
    return groups;
  }
}
