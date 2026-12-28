package dev.rada.ir;

import dev.rada.core.RadaException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ClassLifter {
  private static final Logger LOG = LoggerFactory.getLogger(ClassLifter.class);

  private ClassLifter() {}

  public static ClassIr lift(final ClassModel model) {
    return lift(model, false);
  }

  public static ClassIr lift(final ClassModel model, final boolean failFast) {
    final ClassDesc type = model.thisClass().asSymbol();
    final List<ClassIr.FieldIr> fields = new ArrayList<>();
    for (final FieldModel f : model.fields()) {
      Object constant = null;
      final var attribute = f.findAttribute(Attributes.constantValue());
      if (attribute.isPresent()) {
        constant = ((ConstantValueAttribute) attribute.get()).constant().constantValue();
      }
      fields.add(
          new ClassIr.FieldIr(
              f.fieldName().stringValue(),
              f.fieldTypeSymbol(),
              f.flags().flagsMask(),
              constant,
              fieldSignature(f),
              Annotations.of(f)));
    }
    final List<ClassIr.MethodIr> methods = new ArrayList<>();
    for (final MethodModel m : model.methods()) {
      methods.add(liftMethod(type, m, failFast));
    }
    final List<ClassIr.InnerClassInfo> inner = new ArrayList<>();
    model
        .findAttribute(Attributes.innerClasses())
        .ifPresent(
            a -> {
              for (final var c : ((InnerClassesAttribute) a).classes()) {
                inner.add(
                    new ClassIr.InnerClassInfo(
                        c.innerClass().asSymbol(),
                        c.outerClass().map(o -> o.asSymbol()).orElse(null),
                        c.innerName().map(n -> n.stringValue()).orElse(null),
                        c.flagsMask()));
              }
            });
    return new ClassIr(
        type,
        model.flags().flagsMask(),
        model.superclass().map(s -> s.asSymbol()).orElse(null),
        model.interfaces().stream().map(i -> i.asSymbol()).toList(),
        fields,
        methods,
        inner,
        model.majorVersion(),
        recordComponents(model),
        classSignature(model),
        permitted(model),
        Annotations.of(model));
  }

  private static ClassIr.MethodIr liftMethod(
      final ClassDesc owner, final MethodModel m, final boolean failFast) {
    final List<ClassDesc> exceptions = new ArrayList<>();
    m.findAttribute(Attributes.exceptions())
        .ifPresent(
            a -> ((ExceptionsAttribute) a).exceptions().forEach(e -> exceptions.add(e.asSymbol())));
    final ClassIr.MethodIr shell =
        new ClassIr.MethodIr(
            m.methodName().stringValue(),
            m.methodTypeSymbol(),
            m.flags().flagsMask(),
            exceptions,
            null,
            null,
            methodSignature(m),
            Annotations.of(m),
            Annotations.defaultOf(m));
    if (m.code().isEmpty()) {
      return shell;
    }
    try {
      return shell.withBody(MethodLifter.lift(owner, m));
    } catch (final RadaException
        | IllegalStateException
        | IndexOutOfBoundsException
        | NullPointerException
        | ClassCastException
        | UnsupportedOperationException e) {
      if (failFast) {
        throw e;
      }
      LOG.warn("Failed to lift {}.{}: {}", owner.displayName(), shell.name(), e.toString());
      return shell.withFailure(e.getClass().getSimpleName() + ": " + e.getMessage());
    }
  }

  private static List<ClassIr.RecordComponent> recordComponents(final ClassModel model) {
    final List<ClassIr.RecordComponent> components = new ArrayList<>();
    model
        .findAttribute(Attributes.record())
        .ifPresent(
            a -> {
              for (final var c : ((java.lang.classfile.attribute.RecordAttribute) a).components()) {
                components.add(
                    new ClassIr.RecordComponent(
                        c.name().stringValue(),
                        ClassDesc.ofDescriptor(c.descriptor().stringValue()),
                        c.findAttribute(Attributes.signature())
                            .map(s -> parseField(s.signature().stringValue()))
                            .orElse(null)));
              }
            });
    return components;
  }

  private static GenericType parseField(final String signature) {
    try {
      return Signatures.parseField(signature);
    } catch (final RuntimeException e) {
      return null;
    }
  }

  private static GenericType fieldSignature(final FieldModel f) {
    return f.findAttribute(Attributes.signature())
        .map(s -> parseField(s.signature().stringValue()))
        .orElse(null);
  }

  private static GenericType.MethodSignature methodSignature(final MethodModel m) {
    return m.findAttribute(Attributes.signature())
        .map(
            s -> {
              try {
                return Signatures.parseMethod(s.signature().stringValue());
              } catch (final RuntimeException e) {
                return null;
              }
            })
        .orElse(null);
  }

  private static GenericType.ClassSignature classSignature(final ClassModel model) {
    return model
        .findAttribute(Attributes.signature())
        .map(
            s -> {
              try {
                return Signatures.parseClass(s.signature().stringValue());
              } catch (final RuntimeException e) {
                return null;
              }
            })
        .orElse(null);
  }

  private static List<ClassDesc> permitted(final ClassModel model) {
    return model
        .findAttribute(Attributes.permittedSubclasses())
        .map(a -> a.permittedSubclasses().stream().map(c -> c.asSymbol()).toList())
        .orElse(List.of());
  }
}
