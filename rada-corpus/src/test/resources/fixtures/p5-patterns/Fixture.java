// min-release: 21
public class Fixture {
  sealed interface Shape permits Circle, Square, Tri {}

  record Circle(int r) implements Shape {}

  record Square(int side) implements Shape {}

  record Tri(int b, int h) implements Shape {}

  static int area(Shape s) {
    return switch (s) {
      case Circle c -> 3 * c.r() * c.r();
      case Square q -> q.side() * q.side();
      case Tri t -> t.b() * t.h() / 2;
    };
  }

  static String size(Shape s) {
    return switch (s) {
      case Circle c when c.r() > 10 -> "big circle";
      case Circle c -> "circle";
      case Square q when q.side() > 5 && q.side() < 100 -> "mid square";
      case Square q -> "square";
      case Tri t -> "tri";
    };
  }

  static String describe(Object o) {
    switch (o) {
      case Integer i when i > 5:
        return "big";
      case Integer i:
        return "int";
      case String t:
        return "str".concat(t);
      case null:
        return "null";
      default:
        return "other";
    }
  }

  static String exhaustiveStatement(Shape s) {
    String r = "";
    switch (s) {
      case Circle c:
        r = "c";
        break;
      case Square q:
        r = "s";
        break;
      case Tri t:
        r = "t";
        break;
    }
    return r;
  }

  static int inLoop(Object[] items) {
    int total = 0;
    for (Object item : items) {
      switch (item) {
        case Integer i when i < 0:
          continue;
        case Integer i:
          total += i;
          break;
        case String s:
          total += s.length();
          break;
        default:
          total += 100;
      }
    }
    return total;
  }

  public static String run() {
    return new StringBuilder()
        .append(area(new Circle(2))).append(area(new Square(3))).append(area(new Tri(4, 5))).append('|')
        .append(size(new Circle(11))).append(size(new Circle(1))).append(size(new Square(6))).append(size(new Square(200))).append(size(new Tri(1, 1))).append('|')
        .append(describe(9)).append(describe(1)).append(describe("x")).append(describe(null)).append(describe(2.5)).append('|')
        .append(exhaustiveStatement(new Circle(1))).append(exhaustiveStatement(new Tri(1, 1))).append('|')
        .append(inLoop(new Object[] {5, -3, "four", 2.0}))
        .toString();
  }
}
