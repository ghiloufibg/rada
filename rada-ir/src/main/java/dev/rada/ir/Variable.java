package dev.rada.ir;

import java.lang.constant.ClassDesc;

/** A source-level variable. Identity is the name, which is unique within a method. */
public record Variable(String name, ClassDesc type, boolean parameter) {
  public Variable withType(final ClassDesc newType) {
    return new Variable(name, newType, parameter);
  }

  public Variable renamed(final String newName) {
    return new Variable(newName, type, parameter);
  }
}
