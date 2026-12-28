package dev.rada.cli;

import dev.rada.ir.ClassIr;
import dev.rada.ir.Expr;
import dev.rada.ir.Exprs;
import dev.rada.ir.Flags;
import dev.rada.ir.Stmt;
import dev.rada.printer.ClassUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Static field initialisers are compiled into the class initialiser, in field order. Where the
 * leading statements of it are plain assignments to the class's own fields they are turned back
 * into initialisers; interfaces, which cannot have a static block, need this to be printable at
 * all.
 */
final class FieldInitializers {
  record Result(Map<String, Expr> initializers, List<ClassUnit.MethodSource> methods) {}

  private FieldInitializers() {}

  static Result recover(final ClassIr ir, final List<ClassUnit.MethodSource> methods) {
    final Map<String, Expr> initializers = new LinkedHashMap<>();
    final List<ClassUnit.MethodSource> result = new ArrayList<>();
    for (final ClassUnit.MethodSource source : methods) {
      if (source.method().name().equals("<clinit>") && source.body() != null) {
        result.add(source.withBody(extract(ir, source.body(), initializers)));
      } else {
        result.add(source);
      }
    }
    return new Result(initializers, result);
  }

  private static List<Stmt> extract(
      final ClassIr ir, final List<Stmt> body, final Map<String, Expr> initializers) {
    final List<ClassIr.FieldIr> fields = ir.fields();
    int lastIndex = -1;
    int consumed = 0;
    for (final Stmt s : body) {
      if (!(s instanceof Stmt.Assign a)
          || !(a.target() instanceof Expr.FieldGet f)
          || f.target() != null
          || !f.owner().equals(ir.type())
          || mentionsLocal(a.value())) {
        break;
      }
      final int index = indexOf(fields, f.name());
      if (index <= lastIndex
          || !Flags.has(fields.get(index).flags(), Flags.STATIC)
          || Flags.has(fields.get(index).flags(), Flags.ENUM)
          || Flags.has(fields.get(index).flags(), Flags.SYNTHETIC)
          || fields.get(index).constant() != null
          || initializers.containsKey(f.name())) {
        break;
      }
      initializers.put(f.name(), a.value());
      lastIndex = index;
      consumed++;
    }
    return body.subList(consumed, body.size());
  }

  private static int indexOf(final List<ClassIr.FieldIr> fields, final String name) {
    for (int i = 0; i < fields.size(); i++) {
      if (fields.get(i).name().equals(name)) {
        return i;
      }
    }
    return -1;
  }

  private static boolean mentionsLocal(final Expr value) {
    final boolean[] found = {false};
    Exprs.transform(
        value,
        x -> {
          if (x instanceof Expr.Var) {
            found[0] = true;
          }
          return x;
        });
    return found[0];
  }
}
