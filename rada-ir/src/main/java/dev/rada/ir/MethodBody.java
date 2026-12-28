package dev.rada.ir;

import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Map;

/** genericTypes holds the declared generic types of locals, from the LocalVariableTypeTable. */
public record MethodBody(
    MethodTypeDesc descriptor,
    boolean isStatic,
    Variable thisVariable,
    List<Variable> parameters,
    Cfg cfg,
    Map<Variable, GenericType> genericTypes) {
  public MethodBody {
    parameters = List.copyOf(parameters);
    genericTypes = Map.copyOf(genericTypes);
  }

  public MethodBody withCfg(final Cfg newCfg) {
    return new MethodBody(descriptor, isStatic, thisVariable, parameters, newCfg, genericTypes);
  }
}
