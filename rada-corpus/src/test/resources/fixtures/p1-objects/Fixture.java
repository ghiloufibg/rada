public class Fixture {
  static class Point {
    final int x;
    final int y;

    Point(int x, int y) {
      this.x = x;
      this.y = y;
    }

    Point() {
      this(1, 2);
    }

    Point plus(Point o) {
      return new Point(x + o.x, y + o.y);
    }

    @Override
    public String toString() {
      return new StringBuilder().append('(').append(x).append(',').append(y).append(')').toString();
    }
  }

  static class Base {
    int id;

    Base(int id) {
      this.id = id;
    }

    String describe() {
      return new StringBuilder().append("base").append(id).toString();
    }
  }

  static class Derived extends Base {
    int extra = 40;

    Derived(int id) {
      super(id + 1);
    }

    @Override
    String describe() {
      return new StringBuilder().append("derived").append(extra).append(super.describe()).toString();
    }
  }

  static Object make() {
    return new Object();
  }

  public static String run() {
    Point p = new Point().plus(new Point(10, 20));
    Base b = new Derived(7);
    make();
    return new StringBuilder()
        .append(p.toString())
        .append(b.describe())
        .append(b instanceof Derived)
        .append(new Fixture().hashCode() * 0)
        .toString();
  }
}
