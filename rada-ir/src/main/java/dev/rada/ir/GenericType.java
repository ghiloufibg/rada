package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.util.List;

/** A type as written in source, with type arguments, recovered from a Signature attribute. */
public sealed interface GenericType {
  record Primitive(ClassDesc type) implements GenericType {}

  record TypeVariable(String name) implements GenericType {}

  /** raw is the class without arguments; outer is the enclosing parameterised type, if any. */
  record ClassType(ClassDesc raw, List<GenericType> arguments, ClassType outer)
      implements GenericType {
    public ClassType {
      arguments = List.copyOf(arguments);
    }
  }

  record ArrayType(GenericType component) implements GenericType {}

  enum WildcardKind {
    UNBOUNDED,
    EXTENDS,
    SUPER
  }

  /** bound is null for an unbounded wildcard. */
  record Wildcard(WildcardKind kind, GenericType bound) implements GenericType {}

  record TypeParameter(String name, List<GenericType> bounds) {
    public TypeParameter {
      bounds = List.copyOf(bounds);
    }
  }

  record MethodSignature(
      List<TypeParameter> typeParameters,
      List<GenericType> parameters,
      GenericType returnType,
      List<GenericType> thrown) {
    public MethodSignature {
      typeParameters = List.copyOf(typeParameters);
      parameters = List.copyOf(parameters);
      thrown = List.copyOf(thrown);
    }
  }

  record ClassSignature(
      List<TypeParameter> typeParameters, GenericType superclass, List<GenericType> interfaces) {
    public ClassSignature {
      typeParameters = List.copyOf(typeParameters);
      interfaces = List.copyOf(interfaces);
    }
  }
}
