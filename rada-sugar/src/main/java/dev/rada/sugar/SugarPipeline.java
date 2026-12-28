package dev.rada.sugar;

import dev.rada.core.SourceLevel;
import dev.rada.ir.MethodBody;
import dev.rada.ir.Stmt;
import dev.rada.ir.Variable;
import dev.rada.types.CopyCoalescing;
import dev.rada.types.DeclarationPlacement;
import dev.rada.types.LocalTypeInference;
import dev.rada.types.TempInlining;
import java.util.ArrayList;
import java.util.List;

/** Runs the passes that turn structured but low-level statements into idiomatic Java. */
public final class SugarPipeline {
  private SugarPipeline() {}

  public static List<Stmt> apply(
      final List<Stmt> structured, final MethodBody body, final SourceLevel level) {
    final var returnType = body.descriptor().returnType();
    List<Stmt> s = structured;
    s = CopyCoalescing.apply(s);
    s = TempInlining.apply(s);
    s = TernaryRecovery.apply(s);
    s = LocalTypeInference.apply(s, returnType);
    s = BooleanContext.apply(s, returnType);
    s = ExpressionCleanup.apply(s);
    s = ControlFlowCleanup.apply(s);
    s = AssertRecovery.apply(s);
    s = FinallyCopyRemoval.apply(s);
    s = TryRecovery.apply(s);
    s = TempInlining.apply(s);
    for (int round = 0; round < 3; round++) {
      s = ArrayLiteralRecovery.apply(s);
      s = TempInlining.apply(s);
    }
    s = ConcatenationRecovery.apply(s);
    s = AutoboxingCleanup.apply(s, returnType);
    final List<Variable> declared = new ArrayList<>(body.parameters());
    if (body.thisVariable() != null) {
      declared.add(body.thisVariable());
    }
    s = PatternSwitchRecovery.apply(s);
    s = DeclarationPlacement.apply(s, declared);
    s = ForLoopRecovery.apply(s);
    s = ForEachRecovery.apply(s);
    s = StringSwitchRecovery.apply(s);
    if (level.supportsSwitchExpressions()) {
      s = SwitchExpressionRecovery.apply(s);
    }
    return s;
  }
}
