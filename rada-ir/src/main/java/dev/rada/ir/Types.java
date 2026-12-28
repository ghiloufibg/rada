package dev.rada.ir;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;

/** Helpers over {@link ClassDesc}, which is used as the type representation throughout. */
public final class Types {
  public static final ClassDesc OBJECT = ConstantDescs.CD_Object;
  public static final ClassDesc STRING = ConstantDescs.CD_String;
  public static final ClassDesc INT = ConstantDescs.CD_int;
  public static final ClassDesc LONG = ConstantDescs.CD_long;
  public static final ClassDesc FLOAT = ConstantDescs.CD_float;
  public static final ClassDesc DOUBLE = ConstantDescs.CD_double;
  public static final ClassDesc BOOLEAN = ConstantDescs.CD_boolean;
  public static final ClassDesc BYTE = ConstantDescs.CD_byte;
  public static final ClassDesc SHORT = ConstantDescs.CD_short;
  public static final ClassDesc CHAR = ConstantDescs.CD_char;
  public static final ClassDesc VOID = ConstantDescs.CD_void;
  public static final ClassDesc NULL_TYPE = ClassDesc.of("dev.rada.Null");

  private Types() {}

  public static boolean isIntLike(final ClassDesc t) {
    return t.equals(INT)
        || t.equals(BOOLEAN)
        || t.equals(BYTE)
        || t.equals(SHORT)
        || t.equals(CHAR);
  }

  public static boolean isNarrowInt(final ClassDesc t) {
    return t.equals(BOOLEAN) || t.equals(BYTE) || t.equals(SHORT) || t.equals(CHAR);
  }

  public static boolean isNumeric(final ClassDesc t) {
    return t.isPrimitive() && !t.equals(BOOLEAN) && !t.equals(VOID);
  }

  public static boolean isWide(final ClassDesc t) {
    return t.equals(LONG) || t.equals(DOUBLE);
  }

  public static boolean isReference(final ClassDesc t) {
    return !t.isPrimitive();
  }

  public static ClassDesc componentOf(final ClassDesc arrayType) {
    return arrayType.isArray() ? arrayType.componentType() : OBJECT;
  }

  /** Binary (internal) name with slashes, e.g. {@code java/util/Map$Entry}. */
  public static String internalName(final ClassDesc t) {
    final String d = t.descriptorString();
    return d.substring(1, d.length() - 1);
  }

  public static ClassDesc ofInternal(final String internalName) {
    return ClassDesc.ofInternalName(internalName);
  }
}
