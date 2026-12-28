// min-release: 17
public class Fixture {
  sealed interface Shape permits Circle, Square, Rect {}

  record Circle(int r) implements Shape {}

  record Square(int side) implements Shape {}

  static final class Rect implements Shape {
    final int w;
    final int h;

    Rect(int w, int h) {
      this.w = w;
      this.h = h;
    }
  }

  static int area(Shape s) {
    if (s instanceof Circle c) {
      return 3 * c.r() * c.r();
    }
    if (s instanceof Square sq && sq.side() > 0) {
      return sq.side() * sq.side();
    }
    if (!(s instanceof Rect r)) {
      return -1;
    }
    return r.w * r.h;
  }

  static String describe(Object o) {
    if (o instanceof String t) {
      return "s".concat(String.valueOf(t.length()));
    } else if (o instanceof Integer i) {
      return "i".concat(String.valueOf(i + 1));
    }
    return "?";
  }

  static int days(int month) {
    return switch (month) {
      case 2 -> 28;
      case 4, 6, 9, 11 -> 30;
      default -> 31;
    };
  }

  static String name(int n) {
    String s =
        switch (n) {
          case 1 -> "one";
          case 2 -> "two";
          default -> {
            String t = "many";
            yield t.concat("!");
          }
        };
    return s;
  }

  static int oldStyle(int x) {
    return switch (x) {
      case 1:
        yield 10;
      case 2:
        yield 20;
      default:
        yield 0;
    };
  }

  enum Level {
    LOW,
    HIGH
  }

  static String level(Level l) {
    return switch (l) {
      case LOW -> "low";
      case HIGH -> "high";
    };
  }

  static String text(String key) {
    return switch (key) {
      case "a", "b" -> "ab";
      case "c" -> "c";
      default -> throw new IllegalArgumentException(key);
    };
  }

  public static String run() {
    return new StringBuilder()
        .append(area(new Circle(2))).append(area(new Square(3))).append(area(new Square(-1))).append(area(new Rect(2, 5))).append('|')
        .append(describe("abc")).append(describe(41)).append(describe(1.5)).append('|')
        .append(days(2)).append(days(4)).append(days(7)).append('|')
        .append(name(1)).append(name(2)).append(name(9)).append('|')
        .append(oldStyle(1)).append(oldStyle(2)).append(oldStyle(3)).append('|')
        .append(level(Level.LOW)).append(level(Level.HIGH)).append('|')
        .append(text("a")).append(text("c"))
        .toString();
  }
}
