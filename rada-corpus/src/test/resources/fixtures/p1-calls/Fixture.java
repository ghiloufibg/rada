public class Fixture {
  interface Shape {
    int area();
  }

  static class Square implements Shape {
    final int side;

    Square(int side) {
      this.side = side;
    }

    public int area() {
      return side * side;
    }
  }

  static int twice(int x) {
    return x + x;
  }

  static String join(String a, String b) {
    return a.concat("-").concat(b);
  }

  static int sum(int... values) {
    return values.length;
  }

  private int secret(int x) {
    return x * 3;
  }

  int useSecret(int x) {
    return secret(x) + this.secret(x + 1);
  }

  static int nested(int x) {
    return twice(twice(x) + twice(x + 1));
  }

  static String chain() {
    return new StringBuilder().append("a").append(1).append('c').append(2.5).reverse().toString();
  }

  static Object cast(Object o) {
    return (String) o;
  }

  static int viaInterface(Shape s) {
    return s.area() + s.hashCode() * 0;
  }

  public static String run() {
    return new StringBuilder()
        .append(twice(21)).append(',')
        .append(join("x", "y")).append(',')
        .append(sum(1, 2, 3)).append(',')
        .append(new Fixture().useSecret(2)).append(',')
        .append(nested(3)).append(',')
        .append(chain()).append(',')
        .append(cast("str")).append(',')
        .append(viaInterface(new Square(4)))
        .toString();
  }
}
