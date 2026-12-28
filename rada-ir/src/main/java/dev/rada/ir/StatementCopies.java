package dev.rada.ir;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * javac pastes a copy of the finally block, or of a try-with-resources close, in front of every way
 * out of the protected region. This finds those copies so they can be removed again.
 */
public final class StatementCopies {
  private static final Pattern VARIABLE = Pattern.compile("Variable\\[name=([^,]+),");

  private StatementCopies() {}

  /**
   * Two statement lists are copies when they are equal up to the names of variables: each copy was
   * compiled separately and may have been given different local variable slots.
   */
  public static boolean sameUpToRenaming(final List<Stmt> a, final List<Stmt> b) {
    return a.size() == b.size() && canonical(a).equals(canonical(b));
  }

  private static String canonical(final List<Stmt> statements) {
    final Matcher m = VARIABLE.matcher(statements.toString());
    final Map<String, Integer> ids = new HashMap<>();
    final StringBuilder out = new StringBuilder();
    while (m.find()) {
      final int id = ids.computeIfAbsent(m.group(1), k -> ids.size());
      m.appendReplacement(out, Matcher.quoteReplacement("Variable[name=v" + id + ","));
    }
    m.appendTail(out);
    return out.toString();
  }

  /**
   * Removes copies of {@code copy} that directly precede a return, break or continue anywhere
   * inside the list, and a copy at the very end of it (the way the protected region completes
   * normally).
   */
  public static List<Stmt> strip(final List<Stmt> block, final List<Stmt> copy) {
    return stripList(block, copy, true);
  }

  private static List<Stmt> stripList(
      final List<Stmt> block, final List<Stmt> copy, final boolean endFallsOut) {
    if (copy.isEmpty()) {
      return block;
    }
    final List<Stmt> nested = new ArrayList<>(block.size());
    for (int i = 0; i < block.size(); i++) {
      final Stmt s = block.get(i);
      // the arms of an if that ends the list leave it just like the list itself does
      final boolean tailIf = endFallsOut && i == block.size() - 1 && s instanceof Stmt.If;
      nested.add(Stmts.mapBlocks(s, inner -> stripList(inner, copy, tailIf)));
    }
    final List<Stmt> result = new ArrayList<>(nested);
    final int k = copy.size();
    for (int i = result.size() - k; i >= 0; i--) {
      final boolean atEnd = i + k == result.size();
      final boolean beforeExit = !atEnd && isExit(result.get(i + k));
      if ((atEnd && endFallsOut || beforeExit)
          && sameUpToRenaming(result.subList(i, i + k), copy)) {
        for (int j = 0; j < k; j++) {
          result.remove(i);
        }
      }
    }
    return result;
  }

  private static boolean isExit(final Stmt s) {
    return s instanceof Stmt.Return || s instanceof Stmt.Break || s instanceof Stmt.Continue;
  }
}
