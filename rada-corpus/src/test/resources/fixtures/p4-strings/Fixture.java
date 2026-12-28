public class Fixture {
  static String simple(String a, int b) {
    return "a=" + a + ", b=" + b;
  }

  static String chars(char c, int i) {
    return "c" + c + i + 'x' + 1.5 + 2.5f + true + null + 7L;
  }

  static String leadingNumbers(int a, int b) {
    return a + b + "|" + a + b;
  }

  static String leadingChar(char c, int i) {
    return c + "" + i;
  }

  static String compound(int n) {
    String s = "";
    for (int i = 0; i < n; i++) {
      s += i;
      s += ',';
    }
    return s;
  }

  static String nested(String a, String b) {
    return "(" + (a + b) + ")" + (a == null ? "null" : a.length());
  }

  static String withObjects(Object o, StringBuilder sb, long l, double d) {
    return "o=" + o + " sb=" + sb + " l=" + l + " d=" + d;
  }

  static String single(Object o) {
    return "" + o;
  }

  static String arithmeticInside(int a, int b) {
    return "sum=" + (a + b) + " product=" + a * b;
  }

  static String inLoopCondition(String[] parts) {
    String result = "";
    for (String p : parts) {
      result = result + "[" + p + "]";
    }
    return result;
  }

  static String escapes() {
    return "tab\t" + "quote\"" + "back\\slash" + "unicodeé" + "line\n";
  }

  static String stringBuilderUse(int n) {
    StringBuilder sb = new StringBuilder("start");
    sb.append(n).append("end");
    return sb.toString();
  }

  public static String run() {
    return new StringBuilder()
        .append(simple("x", 4)).append('|')
        .append(chars('q', 9)).append('|')
        .append(leadingNumbers(1, 2)).append('|')
        .append(leadingChar('c', 5)).append('|')
        .append(compound(4)).append('|')
        .append(nested("ab", "cd")).append(nested(null, "z")).append('|')
        .append(withObjects(null, new StringBuilder("sb"), 12345678901L, 0.5)).append('|')
        .append(single(null)).append(single("s")).append('|')
        .append(arithmeticInside(3, 4)).append('|')
        .append(inLoopCondition(new String[] {"a", "b"})).append('|')
        .append(escapes()).append('|')
        .append(stringBuilderUse(7))
        .toString();
  }
}
