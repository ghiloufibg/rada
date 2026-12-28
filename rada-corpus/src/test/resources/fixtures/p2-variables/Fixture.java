public class Fixture {
  static String slotReuse(int n) {
    StringBuilder sb = new StringBuilder();
    {
      int a = n + 1;
      int b = a * 2;
      sb.append(b).append(',');
    }
    {
      String s = "text";
      sb.append(s.length()).append(',');
    }
    {
      double d = n / 4.0;
      sb.append(d).append(',');
    }
    {
      long big = 1L << 40;
      sb.append(big).append(',');
    }
    {
      boolean flag = n > 3;
      sb.append(flag);
    }
    return sb.toString();
  }

  static String booleans(int a, int b) {
    boolean lt = a < b;
    boolean eq = a == b;
    boolean either = lt || eq;
    boolean neither = !either;
    boolean both = lt && eq;
    boolean xor = lt ^ eq;
    return new StringBuilder()
        .append(lt).append(eq).append(either).append(neither).append(both).append(xor)
        .toString();
  }

  static boolean flagLoop(int[] values) {
    boolean found = false;
    for (int i = 0; i < values.length; i++) {
      if (values[i] == 7) {
        found = true;
      }
    }
    return found;
  }

  static int booleanToInt(boolean b) {
    return b ? 1 : 0;
  }

  static boolean intToBoolean(int i) {
    return i != 0;
  }

  static char charLoop() {
    char c = 'a';
    for (int i = 0; i < 3; i++) {
      c++;
    }
    return c;
  }

  static short shorts(short a, short b) {
    short s = a;
    s += b;
    s *= 2;
    return s;
  }

  static byte bytes(byte b) {
    b += 100;
    b++;
    return b;
  }

  static int conditionInCondition(int a, int b) {
    if ((a > b ? a : b) > 10) {
      return 1;
    }
    return 0;
  }

  static int booleanArgument(int a) {
    return Boolean.compare(a > 2, a > 5);
  }

  static String nullable(String s) {
    String t = s == null ? "none" : s;
    return t;
  }

  static long mixedTypes(int i, long l, float f, double d) {
    long r = i + l;
    r += (long) (f * d);
    return r;
  }

  static int shadowingScopes(int n) {
    int total = 0;
    for (int i = 0; i < n; i++) {
      int sq = i * i;
      total += sq;
    }
    for (int i = n; i > 0; i--) {
      int cube = i * i * i;
      total -= cube;
    }
    return total;
  }

  static int reassignedParameter(int x) {
    x = x * 2;
    if (x > 10) {
      x -= 3;
    }
    return x;
  }

  public static String run() {
    return new StringBuilder()
        .append(slotReuse(5)).append('|')
        .append(booleans(1, 2)).append(booleans(2, 2)).append(booleans(3, 2)).append('|')
        .append(flagLoop(new int[] {1, 7})).append(flagLoop(new int[] {1})).append('|')
        .append(booleanToInt(true)).append(booleanToInt(false)).append(intToBoolean(0)).append(intToBoolean(5)).append('|')
        .append(charLoop()).append('|')
        .append(shorts((short) 100, (short) 200)).append('|')
        .append(bytes((byte) 20)).append('|')
        .append(conditionInCondition(3, 20)).append(conditionInCondition(3, 2)).append('|')
        .append(booleanArgument(4)).append(booleanArgument(9)).append('|')
        .append(nullable(null)).append(nullable("x")).append('|')
        .append(mixedTypes(3, 4L, 2.5f, 8.0)).append('|')
        .append(shadowingScopes(5)).append('|')
        .append(reassignedParameter(3)).append(reassignedParameter(9))
        .toString();
  }
}
