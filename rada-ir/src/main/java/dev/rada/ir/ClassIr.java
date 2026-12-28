package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

public record ClassIr(
    ClassDesc type,
    int flags,
    ClassDesc superclass,
    List<ClassDesc> interfaces,
    List<FieldIr> fields,
    List<MethodIr> methods,
    List<InnerClassInfo> innerClasses,
    int majorVersion,
    List<RecordComponent> recordComponents) {
  public ClassIr {
    interfaces = List.copyOf(interfaces);
    fields = List.copyOf(fields);
    methods = List.copyOf(methods);
    innerClasses = List.copyOf(innerClasses);
    recordComponents = List.copyOf(recordComponents);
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

  /** constant is the ConstantValue attribute value, or null. */
  public record FieldIr(String name, ClassDesc type, int flags, Object constant) {}

  public record RecordComponent(String name, ClassDesc type) {}

  /** body is null for abstract and native methods and for methods that failed to decompile. */
  public record MethodIr(
      String name,
      MethodTypeDesc descriptor,
      int flags,
      List<ClassDesc> exceptions,
      MethodBody body,
      String failure) {
    public MethodIr {
      exceptions = List.copyOf(exceptions);
    }

    public MethodIr withBody(final MethodBody newBody) {
      return new MethodIr(name, descriptor, flags, exceptions, newBody, failure);
    }

    public MethodIr withFailure(final String message) {
      return new MethodIr(name, descriptor, flags, exceptions, null, message);
    }
  }

  /** outer and simpleName are null for local and anonymous classes. */
  public record InnerClassInfo(ClassDesc inner, ClassDesc outer, String simpleName, int flags) {}
}
