public class Fixture {
  static long widen(int i) {
    return i;
  }

  static int narrow(long l) {
    return (int) l;
  }

  static byte toByte(int i) {
    return (byte) i;
  }

  static char toChar(int i) {
    return (char) i;
  }

  static short toShort(int i) {
    return (short) i;
  }

  static double toDouble(float f) {
    return f;
  }

  static int fromDouble(double d) {
    return (int) d;
  }

  static long fromFloat(float f) {
    return (long) f;
  }

  static float toFloat(long l) {
    return l;
  }

  static int charMath(char c) {
    return c + 1;
  }

  static char charIncrement(char c) {
    c++;
    return c;
  }

  static short shortMath(short s, short t) {
    return (short) (s * t);
  }

  static int boxing() {
    Integer boxed = 41;
    int back = boxed + 1;
    Long l = 5L;
    Double d = 2.5;
    return back + l.intValue() + d.intValue();
  }

  static String strings(Object o) {
    return String.valueOf(o);
  }

  public static String run() {
    return new StringBuilder()
        .append(widen(-7)).append(',')
        .append(narrow(5000000000L)).append(',')
        .append(toByte(300)).append(',')
        .append((int) toChar(65601)).append(',')
        .append(toShort(70000)).append(',')
        .append(toDouble(1.1f)).append(',')
        .append(fromDouble(-3.99)).append(',')
        .append(fromFloat(1e10f)).append(',')
        .append(toFloat(123456789012L)).append(',')
        .append(charMath('a')).append(',')
        .append(charIncrement('y')).append(',')
        .append(shortMath((short) 300, (short) 300)).append(',')
        .append(boxing()).append(',')
        .append(strings(null))
        .toString();
  }
}
