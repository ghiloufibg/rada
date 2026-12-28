public class Fixture {
  enum Day {
    MON,
    TUE,
    WED,
    THU,
    FRI,
    SAT,
    SUN
  }

  static int length(String s) {
    switch (s) {
      case "a":
        return 1;
      case "bb":
        return 2;
      case "Aa":
      case "BB":
        return 3;
      default:
        return 0;
    }
  }

  static String kind(String s) {
    String r;
    switch (s) {
      case "x":
        r = "ex";
        break;
      case "y":
        r = "why";
      case "z":
        r = "zed";
        break;
      default:
        r = "?";
    }
    return r;
  }

  static boolean weekend(Day d) {
    switch (d) {
      case SAT:
      case SUN:
        return true;
      default:
        return false;
    }
  }

  static int fallThrough(Day d) {
    int n = 0;
    switch (d) {
      case MON:
        n += 1;
      case TUE:
        n += 10;
        break;
      case FRI:
        n = 99;
        break;
      default:
        n = -1;
    }
    return n;
  }

  static String inLoop(String[] words) {
    StringBuilder sb = new StringBuilder();
    for (String w : words) {
      switch (w) {
        case "skip":
          continue;
        case "stop":
          return sb.toString();
        default:
          sb.append(w);
      }
      sb.append('.');
    }
    return sb.toString();
  }

  static int noDefault(String s) {
    int r = 0;
    switch (s) {
      case "one":
        r = 1;
        break;
      case "two":
        r = 2;
        break;
    }
    return r;
  }

  public static String run() {
    return new StringBuilder()
        .append(length("a")).append(length("bb")).append(length("Aa")).append(length("BB")).append(length("zz")).append('|')
        .append(kind("x")).append(kind("y")).append(kind("z")).append(kind("w")).append('|')
        .append(weekend(Day.SAT)).append(weekend(Day.SUN)).append(weekend(Day.MON)).append('|')
        .append(fallThrough(Day.MON)).append(',').append(fallThrough(Day.TUE)).append(',').append(fallThrough(Day.FRI)).append(',').append(fallThrough(Day.SUN)).append('|')
        .append(inLoop(new String[] {"a", "skip", "b", "stop", "c"})).append('|')
        .append(noDefault("one")).append(noDefault("two")).append(noDefault("three"))
        .toString();
  }
}
