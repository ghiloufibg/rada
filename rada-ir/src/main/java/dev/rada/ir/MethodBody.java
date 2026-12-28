package dev.rada.ir;

import java.lang.constant.MethodTypeDesc;
import java.util.List;

public record MethodBody(
    MethodTypeDesc descriptor,
    boolean isStatic,
    Variable thisVariable,
    List<Variable> parameters,
    Cfg cfg) {
  public MethodBody {
    parameters = List.copyOf(parameters);
  }

  public MethodBody withCfg(final Cfg newCfg) {
    return new MethodBody(descriptor, isStatic, thisVariable, parameters, newCfg);
  }
}
