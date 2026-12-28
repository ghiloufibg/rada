package dev.rada.sugar;

import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import dev.rada.types.CopyCoalescing;
import dev.rada.types.DeclarationPlacement;
import dev.rada.types.LocalTypeInference;
import dev.rada.types.TempInlining;
import java.util.ArrayList;
import java.util.List;

/** Runs the passes that turn structured but low-level statements into idiomatic Java. */
public final class SugarPipeline {
  private SugarPipeline() {}

  public static List<Stmt> apply(final List<Stmt> structured, final MethodBody body) {
    List<Stmt> s = structured;
    s = CopyCoalescing.apply(s);
    s = TempInlining.apply(s);
    s = TernaryRecovery.apply(s);
    s = LocalTypeInference.apply(s, body.descriptor().returnType());
    s = BooleanContext.apply(s, body.descriptor().returnType());
    s = ExpressionCleanup.apply(s);
    s = ControlFlowCleanup.apply(s);
    s = FinallyCopyRemoval.apply(s);
    s = TryRecovery.apply(s);
    s = TempInlining.apply(s);
    final List<dev.rada.ir.Variable> declared = new ArrayList<>(body.parameters());
    if (body.thisVariable() != null) {
      declared.add(body.thisVariable());
    }
    s = DeclarationPlacement.apply(s, declared);
    s = ForLoopRecovery.apply(s);
    return s;
  }
}
