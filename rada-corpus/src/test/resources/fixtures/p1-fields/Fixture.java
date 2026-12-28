public class Fixture {
  static int counter;
  static final int BASE = 10;
  int value;
  long wide;
  String name;
  double ratio;

  Fixture(int value) {
    this.value = value;
    this.name = "n";
  }

  int bump() {
    value += 3;
    return value;
  }

  int postBump() {
    return value++;
  }

  int preBump() {
    return ++value;
  }

  void setWide(long w) {
    this.wide = w;
    this.wide += 5L;
    this.wide *= 2L;
  }

  static int next() {
    counter += BASE;
    return counter++;
  }

  static int chain() {
    int a = counter = 7;
    return a + counter;
  }

  public static String run() {
    Fixture f = new Fixture(5);
    f.setWide(11L);
    f.ratio = 1.5;
    f.ratio *= 2;
    StringBuilder sb = new StringBuilder();
    sb.append(f.bump()).append(',');
    sb.append(f.postBump()).append(',');
    sb.append(f.preBump()).append(',');
    sb.append(f.value).append(',');
    sb.append(f.wide).append(',');
    sb.append(f.ratio).append(',');
    sb.append(f.name).append(',');
    sb.append(next()).append(',');
    sb.append(next()).append(',');
    sb.append(chain()).append(',');
    sb.append(counter);
    return sb.toString();
  }
}
