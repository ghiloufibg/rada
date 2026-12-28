public class Fixture {
  static int[] make() {
    int[] a = new int[4];
    a[0] = 10;
    a[1] = a[0] + 5;
    a[2] = 7;
    a[3] = a.length;
    return a;
  }

  static int[] literal() {
    return new int[] {3, 1, 4, 1, 5};
  }

  static int compound(int[] a) {
    a[1] += 5;
    a[2] *= 3;
    a[0]++;
    --a[3];
    return a[0] + a[1] + a[2] + a[3];
  }

  static String strings() {
    String[] s = new String[] {"a", "b", "c"};
    s[1] = s[0].concat(s[2]);
    return s[0].concat(s[1]).concat(s[2]).concat(String.valueOf(s.length));
  }

  static long wide() {
    long[] l = new long[3];
    l[0] = 5L;
    l[1] = l[0] << 33;
    l[2] += l[1] + 1;
    return l[0] + l[1] + l[2];
  }

  static double dbl() {
    double[] d = {1.5, 2.5};
    d[0] += d[1];
    return d[0] * d[1];
  }

  static int multi() {
    int[][] m = new int[2][3];
    m[1][2] = 9;
    m[0][1] = m[1][2] + 1;
    return m[0][1] + m[1][2] + m.length + m[0].length;
  }

  static int jagged() {
    int[][] j = {{1}, {2, 3}, {4, 5, 6}};
    return j[2][1] + j[1].length;
  }

  static char chars() {
    char[] c = {'a', 'b'};
    c[0] += 1;
    return c[0];
  }

  static byte bytes() {
    byte[] b = new byte[2];
    b[0] = 120;
    b[0] += 10;
    return b[0];
  }

  static boolean bools() {
    boolean[] f = new boolean[2];
    f[1] = true;
    return f[1];
  }

  public static String run() {
    int[] a = make();
    return new StringBuilder()
        .append(a[0]).append(a[1]).append(a[2]).append(a[3]).append(',')
        .append(literal()[4]).append(',')
        .append(compound(literal())).append(',')
        .append(strings()).append(',')
        .append(wide()).append(',')
        .append(dbl()).append(',')
        .append(multi()).append(',')
        .append(jagged()).append(',')
        .append(chars()).append(',')
        .append(bytes()).append(',')
        .append(bools())
        .toString();
  }
}
