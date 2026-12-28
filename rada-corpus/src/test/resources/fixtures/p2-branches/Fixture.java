public class Fixture {
  static int abs(int x) {
    if (x < 0) {
      return -x;
    }
    return x;
  }

  static String sign(int x) {
    if (x > 0) {
      return "pos";
    } else if (x < 0) {
      return "neg";
    } else {
      return "zero";
    }
  }

  static int max3(int a, int b, int c) {
    int m = a;
    if (b > m) {
      m = b;
    }
    if (c > m) {
      m = c;
    }
    return m;
  }

  static int ifElseAssign(int x) {
    int r;
    if (x % 2 == 0) {
      r = x / 2;
    } else {
      r = 3 * x + 1;
    }
    return r;
  }

  static boolean both(int a, int b) {
    if (a > 0 && b > 0) {
      return true;
    }
    return false;
  }

  static boolean either(int a, int b) {
    if (a > 0 || b > 0) {
      return true;
    }
    return false;
  }

  static int mixed(int a, int b, int c) {
    if ((a > 0 && b > 0) || c > 0) {
      return 1;
    }
    if (a < 0 && (b < 0 || c < 0)) {
      return 2;
    }
    return 3;
  }

  static int nestedIf(int a, int b) {
    int r = 0;
    if (a > 0) {
      if (b > 0) {
        r = 1;
      } else {
        r = 2;
      }
      r += 10;
    } else {
      r = 3;
    }
    return r;
  }

  static int nullChecks(String s, Object o) {
    int r = 0;
    if (s == null) {
      r += 1;
    }
    if (o != null) {
      r += 2;
    }
    if (s != null && s.length() > 2) {
      r += 4;
    }
    return r;
  }

  static boolean comparison(int a, int b) {
    return a < b;
  }

  static boolean negated(int a, int b) {
    return !(a == b);
  }

  static boolean logical(boolean x, boolean y) {
    return (x && !y) || (!x && y);
  }

  static int ternary(int a, int b) {
    return a > b ? a - b : b - a;
  }

  static String ternaryChain(int x) {
    return x < 0 ? "neg" : x == 0 ? "zero" : "pos";
  }

  static int ternaryArg(boolean f) {
    return Math.abs(f ? -5 : 7);
  }

  static boolean floats(double a, double b) {
    boolean r = a < b;
    if (!(a >= b)) {
      r = r && true;
    }
    return r;
  }

  static boolean nan(double a) {
    return a != a;
  }

  static long longs(long a, long b) {
    if (a > b) {
      return a - b;
    }
    return b - a;
  }

  public static String run() {
    return new StringBuilder()
        .append(abs(-4)).append(abs(5)).append(',')
        .append(sign(3)).append(sign(-3)).append(sign(0)).append(',')
        .append(max3(1, 9, 4)).append(max3(7, 2, 3)).append(max3(1, 2, 3)).append(',')
        .append(ifElseAssign(10)).append(ifElseAssign(7)).append(',')
        .append(both(1, 1)).append(both(1, -1)).append(both(-1, 1)).append(',')
        .append(either(1, -1)).append(either(-1, -1)).append(either(-1, 1)).append(',')
        .append(mixed(1, 1, 0)).append(mixed(0, 0, 1)).append(mixed(-1, -1, 0)).append(mixed(-1, 1, -1)).append(mixed(0, 0, 0)).append(',')
        .append(nestedIf(1, 1)).append(nestedIf(1, -1)).append(nestedIf(-1, 0)).append(',')
        .append(nullChecks(null, null)).append(nullChecks("abc", "x")).append(nullChecks("a", null)).append(',')
        .append(comparison(1, 2)).append(comparison(2, 1)).append(negated(1, 1)).append(negated(1, 2)).append(',')
        .append(logical(true, false)).append(logical(true, true)).append(logical(false, true)).append(',')
        .append(ternary(5, 3)).append(ternary(3, 5)).append(',')
        .append(ternaryChain(-1)).append(ternaryChain(0)).append(ternaryChain(1)).append(',')
        .append(ternaryArg(true)).append(ternaryArg(false)).append(',')
        .append(floats(1.0, 2.0)).append(floats(2.0, 1.0)).append(floats(Double.NaN, 1.0)).append(',')
        .append(nan(Double.NaN)).append(nan(1.0)).append(',')
        .append(longs(9L, 4L)).append(longs(4L, 9L))
        .toString();
  }
}
