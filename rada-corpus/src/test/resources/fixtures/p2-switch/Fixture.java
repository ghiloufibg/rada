public class Fixture {
  static String dense(int x) {
    switch (x) {
      case 0:
        return "zero";
      case 1:
        return "one";
      case 2:
        return "two";
      default:
        return "many";
    }
  }

  static int sparse(int x) {
    int r = 0;
    switch (x) {
      case 10:
        r = 1;
        break;
      case 100:
        r = 2;
        break;
      case 1000:
        r = 3;
        break;
      default:
        r = -1;
    }
    return r;
  }

  static int fallThrough(int x) {
    int r = 0;
    switch (x) {
      case 1:
        r += 1;
      case 2:
        r += 10;
        break;
      case 3:
        r += 100;
      default:
        r += 1000;
    }
    return r;
  }

  static int sharedLabels(int x) {
    switch (x) {
      case 1:
      case 2:
      case 3:
        return 10;
      case 4:
        return 20;
      default:
        return 0;
    }
  }

  static int noDefault(int x) {
    int r = 5;
    switch (x) {
      case 1:
        r = 6;
        break;
      case 2:
        r = 7;
        break;
    }
    return r;
  }

  static int inLoop(int n) {
    int total = 0;
    for (int i = 0; i < n; i++) {
      switch (i % 4) {
        case 0:
          total += 1;
          break;
        case 1:
          continue;
        case 2:
          total += 100;
          break;
        default:
          total += 10000;
      }
      total += 5;
    }
    return total;
  }

  static String chars(char c) {
    switch (c) {
      case 'a':
        return "A";
      case 'b':
        return "B";
      default:
        return "?";
    }
  }

  static int negativeKeys(int x) {
    switch (x) {
      case -1:
        return 1;
      case -5:
        return 5;
      default:
        return 0;
    }
  }

  public static String run() {
    return new StringBuilder()
        .append(dense(0)).append(dense(1)).append(dense(2)).append(dense(9)).append(',')
        .append(sparse(10)).append(sparse(100)).append(sparse(1000)).append(sparse(5)).append(',')
        .append(fallThrough(1)).append(',').append(fallThrough(2)).append(',').append(fallThrough(3)).append(',').append(fallThrough(4)).append(',')
        .append(sharedLabels(2)).append(sharedLabels(4)).append(sharedLabels(8)).append(',')
        .append(noDefault(1)).append(noDefault(2)).append(noDefault(3)).append(',')
        .append(inLoop(9)).append(',')
        .append(chars('a')).append(chars('b')).append(chars('z')).append(',')
        .append(negativeKeys(-1)).append(negativeKeys(-5)).append(negativeKeys(3))
        .toString();
  }
}
