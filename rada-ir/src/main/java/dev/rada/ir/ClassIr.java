package dev.rada.ir;

import dev.rada.ir.GenericType.ClassSignature;
import dev.rada.ir.GenericType.MethodSignature;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

/** signature and the permitted subclasses are null or empty when the class has none. */
public record ClassIr(
    ClassDesc type,
    int flags,
    ClassDesc superclass,
    List<ClassDesc> interfaces,
    List<FieldIr> fields,
    List<MethodIr> methods,
    List<InnerClassInfo> innerClasses,
    int majorVersion,
    List<RecordComponent> recordComponents,
    ClassSignature signature,
    List<ClassDesc> permittedSubclasses,
    List<AnnotationIr> annotations) {
  public ClassIr {
    interfaces = List.copyOf(interfaces);
    fields = List.copyOf(fields);
    methods = List.copyOf(methods);
    innerClasses = List.copyOf(innerClasses);
    recordComponents = List.copyOf(recordComponents);
    permittedSubclasses = List.copyOf(permittedSubclasses);
    annotations = List.copyOf(annotations);
  }

  public boolean isInterface() {
    return Flags.has(flags, Flags.INTERFACE);
  }

  public boolean isEnum() {
    return Flags.has(flags, Flags.ENUM);
  }

  public boolean isRecord() {
    return superclass != null && superclass.descriptorString().equals("Ljava/lang/Record;");
  }

  public boolean isSealed() {
    return !permittedSubclasses.isEmpty();
  }

  /** constant is the ConstantValue attribute value, or null. */
  public record FieldIr(
      String name,
      ClassDesc type,
      int flags,
      Object constant,
      GenericType signature,
      List<AnnotationIr> annotations) {
    public FieldIr {
      annotations = List.copyOf(annotations);
    }
  }

  public record RecordComponent(String name, ClassDesc type, GenericType signature) {}

  /** body is null for abstract and native methods and for methods that failed to decompile. */
  public record MethodIr(
      String name,
      MethodTypeDesc descriptor,
      int flags,
      List<ClassDesc> exceptions,
      MethodBody body,
      String failure,
      MethodSignature signature,
      List<AnnotationIr> annotations,
      AnnotationIr.Value annotationDefault) {
    public MethodIr {
      exceptions = List.copyOf(exceptions);
      annotations = List.copyOf(annotations);
    }

    public MethodIr withBody(final MethodBody newBody) {
      return new MethodIr(
          name,
          descriptor,
          flags,
          exceptions,
          newBody,
          failure,
          signature,
          annotations,
          annotationDefault);
    }

    public MethodIr withFailure(final String message) {
      return new MethodIr(
          name,
          descriptor,
          flags,
          exceptions,
          null,
          message,
          signature,
          annotations,
          annotationDefault);
    }
  }

  /** outer and simpleName are null for local and anonymous classes. */
  public record InnerClassInfo(ClassDesc inner, ClassDesc outer, String simpleName, int flags) {}
}
