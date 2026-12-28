public class Fixture {
  static int addInts(int a, int b) {
    return a + b;
  }

  static int mixInts(int a, int b, int c) {
    return (a + b) * c - (a ^ b) + (a & c) - (b | c);
  }

  static long mixLongs(long a, long b) {
    return a * b + (a << 3) - (b >> 2) + (a >>> 1);
  }

  static int shifts(int a, int n) {
    return (a << n) + (a >> n) + (a >>> n);
  }

  static float floats(float a, float b) {
    return a * b + a / b - a % b;
  }

  static double doubles(double a, double b) {
    return a * b + a / b - a % b + -a;
  }

  static int negate(int a) {
    return -a + ~a;
  }

  static int locals(int a) {
    int b = a + 1;
    int c = b * 2;
    int d = c - a;
    return d;
  }

  static int reuse(int a) {
    int sum = a + 1;
    int first = sum * 2;
    long other = first;
    other = other * 3L;
    return first + (int) other;
  }

  static int compound(int a) {
    a += 5;
    a *= 3;
    a -= 2;
    a <<= 1;
    a ^= 7;
    return a;
  }

  static int increments(int a) {
    a++;
    ++a;
    a--;
    return a + 100;
  }

  static int callOrder(int i) {
    return Math.max(i++, i) * 10 + i;
  }

  static int constants() {
    return 100000 + 65536 - 32768 + 127 + 1 + 5 + 0 + -1;
  }

  public static String run() {
    return new StringBuilder()
        .append(addInts(3, 4)).append(',')
        .append(mixInts(5, 7, 11)).append(',')
        .append(mixLongs(123456789L, 987L)).append(',')
        .append(shifts(-1024, 3)).append(',')
        .append(floats(3.5f, 1.25f)).append(',')
        .append(doubles(2.75, 0.5)).append(',')
        .append(negate(9)).append(',')
        .append(locals(10)).append(',')
        .append(reuse(4)).append(',')
        .append(compound(6)).append(',')
        .append(increments(40)).append(',')
        .append(callOrder(3)).append(',')
        .append(constants())
        .toString();
  }
}
