import java.util.function.IntSupplier;

public class Fixture {
  enum Color {
    RED,
    GREEN,
    BLUE
  }

  enum Planet {
    MERCURY(3.3e23, 2.44e6),
    EARTH(5.97e24, 6.37e6);

    private final double mass;
    private final double radius;

    Planet(double mass, double radius) {
      this.mass = mass;
      this.radius = radius;
    }

    double gravity() {
      return mass / (radius * radius);
    }
  }

  enum Operation {
    PLUS("+") {
      @Override
      int apply(int a, int b) {
        return a + b;
      }
    },
    TIMES("*") {
      @Override
      int apply(int a, int b) {
        return a * b;
      }
    };

    final String symbol;

    Operation(String symbol) {
      this.symbol = symbol;
    }

    abstract int apply(int a, int b);
  }

  enum Level implements IntSupplier {
    LOW(1),
    MEDIUM,
    HIGH(10);

    final int weight;

    Level() {
      this(5);
    }

    Level(int weight) {
      this.weight = weight;
    }

    @Override
    public int getAsInt() {
      return weight;
    }

    static Level of(int x) {
      return x > 7 ? HIGH : x > 3 ? MEDIUM : LOW;
    }
  }

  static String describe(Color c) {
    return c.name() + c.ordinal();
  }

  public static String run() {
    StringBuilder sb = new StringBuilder();
    for (Color c : Color.values()) {
      sb.append(describe(c)).append(',');
    }
    sb.append(Color.valueOf("GREEN").compareTo(Color.BLUE)).append('|');
    sb.append((long) Planet.EARTH.gravity()).append('|');
    sb.append(Operation.PLUS.apply(3, 4)).append(Operation.TIMES.apply(3, 4)).append(Operation.TIMES.symbol).append('|');
    sb.append(Level.of(1).getAsInt()).append(Level.of(5).getAsInt()).append(Level.of(9).getAsInt()).append('|');
    sb.append(Level.valueOf("HIGH").weight);
    return sb.toString();
  }
}
