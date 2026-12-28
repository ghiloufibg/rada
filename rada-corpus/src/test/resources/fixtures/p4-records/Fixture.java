// min-release: 17
public class Fixture {
  interface Tagged {
    String tag();
  }

  record Point(int x, int y) {
    int sum() {
      return x + y;
    }

    static Point origin() {
      return new Point(0, 0);
    }
  }

  record Range(int lo, int hi) {
    Range {
      if (lo > hi) {
        int t = lo;
        lo = hi;
        hi = t;
      }
    }

    int length() {
      return hi - lo;
    }
  }

  record Pair(Object first, Object second) implements Tagged {
    @Override
    public String tag() {
      return "pair";
    }
  }

  record Wide(long a, double b, boolean c, char d) {}

  record Explicit(int v) {
    Explicit(int v) {
      this.v = v * 2;
    }

    public int v() {
      return v + 1;
    }
  }

  record Empty() {}

  public static String run() {
    Point p = new Point(3, 4);
    Range r = new Range(9, 2);
    Pair pair = new Pair("a", 1);
    return new StringBuilder()
        .append(p).append(p.sum()).append(Point.origin()).append(p.equals(new Point(3, 4))).append('|')
        .append(r).append(r.length()).append('|')
        .append(pair.tag()).append(pair.first()).append('|')
        .append(new Wide(1L, 2.5, true, 'z')).append('|')
        .append(new Explicit(5)).append(new Explicit(5).v()).append('|')
        .append(new Empty()).append(p.hashCode() == new Point(3, 4).hashCode())
        .toString();
  }
}
