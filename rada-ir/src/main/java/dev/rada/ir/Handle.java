package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;

/** A direct method handle: the target a lambda or method reference was compiled to. */
public record Handle(
    Kind kind, ClassDesc owner, String name, MethodTypeDesc descriptor, boolean ownerIsInterface) {
  public enum Kind {
    STATIC,
    VIRTUAL,
    SPECIAL,
    CONSTRUCTOR
  }
}
