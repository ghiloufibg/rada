package dev.rada.ir;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

/** Reads annotation attributes into {@link AnnotationIr}. */
final class Annotations {
  private Annotations() {}

  /** Runtime-visible and class-retention annotations, in that order. */
  static List<AnnotationIr> of(final AttributedElement element) {
    try {
      return read(element);
    } catch (final RuntimeException e) {
      // annotations are detail: a malformed one must not cost the whole class
      return List.of();
    }
  }

  private static List<AnnotationIr> read(final AttributedElement element) {
    final List<AnnotationIr> result = new ArrayList<>();
    element
        .findAttribute(Attributes.runtimeVisibleAnnotations())
        .ifPresent(a -> a.annotations().forEach(x -> result.add(convert(x))));
    element
        .findAttribute(Attributes.runtimeInvisibleAnnotations())
        .ifPresent(a -> a.annotations().forEach(x -> result.add(convert(x))));
    return result;
  }

  static AnnotationIr.Value defaultOf(final AttributedElement element) {
    return element
        .findAttribute(Attributes.annotationDefault())
        .map(a -> value(a.defaultValue()))
        .orElse(null);
  }

  private static AnnotationIr convert(final Annotation annotation) {
    final List<AnnotationIr.Element> elements = new ArrayList<>();
    for (final AnnotationElement e : annotation.elements()) {
      elements.add(new AnnotationIr.Element(e.name().stringValue(), value(e.value())));
    }
    return new AnnotationIr(ClassDesc.ofDescriptor(annotation.className().stringValue()), elements);
  }

  private static AnnotationIr.Value value(final AnnotationValue v) {
    return switch (v) {
      case AnnotationValue.OfEnum e ->
          new AnnotationIr.Value.EnumConstant(
              ClassDesc.ofDescriptor(e.className().stringValue()), e.constantName().stringValue());
      case AnnotationValue.OfClass c ->
          new AnnotationIr.Value.ClassLiteral(ClassDesc.ofDescriptor(c.className().stringValue()));
      case AnnotationValue.OfAnnotation a -> new AnnotationIr.Value.Nested(convert(a.annotation()));
      case AnnotationValue.OfArray a ->
          new AnnotationIr.Value.Array(a.values().stream().map(Annotations::value).toList());
      case AnnotationValue.OfConstant c -> constant(c);
      default -> throw new IllegalStateException("Unsupported annotation value " + v);
    };
  }

  private static AnnotationIr.Value constant(final AnnotationValue.OfConstant c) {
    final Object value = c.resolvedValue();
    final Expr.Literal literal =
        switch (c.tag()) {
          case 'Z' -> new Expr.Literal(asInt(value) != 0, Types.BOOLEAN);
          case 'C' -> new Expr.Literal((char) asInt(value), Types.CHAR);
          case 'B' -> new Expr.Literal(asInt(value), Types.BYTE);
          case 'S' -> new Expr.Literal(asInt(value), Types.SHORT);
          case 'I' -> new Expr.Literal(asInt(value), Types.INT);
          case 'J' -> new Expr.Literal(value, Types.LONG);
          case 'F' -> new Expr.Literal(value, Types.FLOAT);
          case 'D' -> new Expr.Literal(value, Types.DOUBLE);
          default -> new Expr.Literal(value, Types.STRING);
        };
    return new AnnotationIr.Value.Constant(literal);
  }

  /** The class file stores boolean, byte, char, short and int constants alike, as int. */
  private static int asInt(final Object value) {
    return switch (value) {
      case Boolean b -> b ? 1 : 0;
      case Character ch -> ch;
      case Number n -> n.intValue();
      default -> throw new IllegalStateException("Unexpected annotation constant " + value);
    };
  }
}
