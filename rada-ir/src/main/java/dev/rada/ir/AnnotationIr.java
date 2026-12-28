package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.util.List;

/** An annotation as written in source: its type and the elements given explicitly. */
public record AnnotationIr(ClassDesc type, List<Element> elements) {
  public AnnotationIr {
    elements = List.copyOf(elements);
  }

  public record Element(String name, Value value) {}

  public sealed interface Value {
    /** A primitive or String constant; the literal carries the exact Java type. */
    record Constant(Expr.Literal literal) implements Value {}

    record EnumConstant(ClassDesc type, String name) implements Value {}

    record ClassLiteral(ClassDesc type) implements Value {}

    record Nested(AnnotationIr annotation) implements Value {}

    record Array(List<Value> values) implements Value {
      public Array {
        values = List.copyOf(values);
      }
    }
  }
}
