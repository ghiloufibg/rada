package dev.rada.ir;

import dev.rada.ir.GenericType.ArrayType;
import dev.rada.ir.GenericType.ClassSignature;
import dev.rada.ir.GenericType.ClassType;
import dev.rada.ir.GenericType.MethodSignature;
import dev.rada.ir.GenericType.Primitive;
import dev.rada.ir.GenericType.TypeParameter;
import dev.rada.ir.GenericType.TypeVariable;
import dev.rada.ir.GenericType.Wildcard;
import dev.rada.ir.GenericType.WildcardKind;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

/** Parser for the Signature attribute grammar of JVMS 4.7.9.1. */
public final class Signatures {
  private final String text;
  private int position;

  private Signatures(final String text) {
    this.text = text;
  }

  public static GenericType parseField(final String signature) {
    return new Signatures(signature).referenceOrPrimitive();
  }

  public static MethodSignature parseMethod(final String signature) {
    return new Signatures(signature).method();
  }

  public static ClassSignature parseClass(final String signature) {
    return new Signatures(signature).classSignature();
  }

  private ClassSignature classSignature() {
    final List<TypeParameter> parameters = typeParameters();
    final GenericType superclass = referenceOrPrimitive();
    final List<GenericType> interfaces = new ArrayList<>();
    while (position < text.length()) {
      interfaces.add(referenceOrPrimitive());
    }
    return new ClassSignature(parameters, superclass, interfaces);
  }

  private MethodSignature method() {
    final List<TypeParameter> parameters = typeParameters();
    expect('(');
    final List<GenericType> arguments = new ArrayList<>();
    while (peek() != ')') {
      arguments.add(referenceOrPrimitive());
    }
    expect(')');
    final GenericType result = peek() == 'V' ? voidType() : referenceOrPrimitive();
    final List<GenericType> thrown = new ArrayList<>();
    while (position < text.length() && peek() == '^') {
      position++;
      thrown.add(referenceOrPrimitive());
    }
    return new MethodSignature(parameters, arguments, result, thrown);
  }

  private GenericType voidType() {
    position++;
    return new Primitive(Types.VOID);
  }

  private List<TypeParameter> typeParameters() {
    final List<TypeParameter> result = new ArrayList<>();
    if (peek() != '<') {
      return result;
    }
    position++;
    while (peek() != '>') {
      final int colon = text.indexOf(':', position);
      final String name = text.substring(position, colon);
      position = colon;
      final List<GenericType> bounds = new ArrayList<>();
      while (position < text.length() && peek() == ':') {
        position++;
        if (peek() != ':' && peek() != '>') {
          bounds.add(referenceOrPrimitive());
        }
      }
      result.add(new TypeParameter(name, bounds));
    }
    position++;
    return result;
  }

  private GenericType referenceOrPrimitive() {
    final char c = peek();
    return switch (c) {
      case 'L' -> classType();
      case 'T' -> typeVariable();
      case '[' -> {
        position++;
        yield new ArrayType(referenceOrPrimitive());
      }
      default -> primitive(c);
    };
  }

  private GenericType primitive(final char c) {
    position++;
    final ClassDesc type =
        switch (c) {
          case 'B' -> Types.BYTE;
          case 'C' -> Types.CHAR;
          case 'D' -> Types.DOUBLE;
          case 'F' -> Types.FLOAT;
          case 'I' -> Types.INT;
          case 'J' -> Types.LONG;
          case 'S' -> Types.SHORT;
          case 'Z' -> Types.BOOLEAN;
          case 'V' -> Types.VOID;
          default ->
              throw new IllegalArgumentException("Bad signature " + text + " at " + position);
        };
    return new Primitive(type);
  }

  private GenericType typeVariable() {
    position++;
    final int end = text.indexOf(';', position);
    final String name = text.substring(position, end);
    position = end + 1;
    return new TypeVariable(name);
  }

  private GenericType classType() {
    expect('L');
    final StringBuilder binaryName = new StringBuilder();
    ClassType current = null;
    while (true) {
      final int start = position;
      while (peek() != '<' && peek() != ';' && peek() != '.') {
        position++;
      }
      binaryName.append(text, start, position);
      final List<GenericType> arguments = new ArrayList<>();
      if (peek() == '<') {
        position++;
        while (peek() != '>') {
          arguments.add(typeArgument());
        }
        position++;
      }
      current = new ClassType(ClassDesc.ofInternalName(binaryName.toString()), arguments, current);
      if (peek() == '.') {
        position++;
        binaryName.append('$');
      } else {
        break;
      }
    }
    expect(';');
    return current;
  }

  private GenericType typeArgument() {
    final char c = peek();
    if (c == '*') {
      position++;
      return new Wildcard(WildcardKind.UNBOUNDED, null);
    }
    if (c == '+') {
      position++;
      return new Wildcard(WildcardKind.EXTENDS, referenceOrPrimitive());
    }
    if (c == '-') {
      position++;
      return new Wildcard(WildcardKind.SUPER, referenceOrPrimitive());
    }
    return referenceOrPrimitive();
  }

  private char peek() {
    return text.charAt(position);
  }

  private void expect(final char c) {
    if (peek() != c) {
      throw new IllegalArgumentException(
          "Bad signature " + text + ": expected " + c + " at " + position);
    }
    position++;
  }
}
