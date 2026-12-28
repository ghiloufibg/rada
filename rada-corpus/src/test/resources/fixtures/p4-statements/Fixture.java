public class Fixture {
  static int sumArray(int[] values) {
    int sum = 0;
    for (int v : values) {
      sum += v;
    }
    return sum;
  }

  static String joinArray(String[] words) {
    StringBuilder sb = new StringBuilder();
    for (String w : words) {
      sb.append(w).append(';');
    }
    return sb.toString();
  }

  static int nestedForEach(int[][] matrix) {
    int total = 0;
    for (int[] row : matrix) {
      for (int cell : row) {
        total += cell * 2;
      }
    }
    return total;
  }

  static int forEachWithBreak(int[] values, int stop) {
    int count = 0;
    for (int v : values) {
      if (v == stop) {
        break;
      }
      if (v < 0) {
        continue;
      }
      count += v;
    }
    return count;
  }

  static long forEachLongs(long[] values) {
    long product = 1;
    for (long v : values) {
      product *= v;
    }
    return product;
  }

  static int checked(int x) {
    assert x > 0 : "must be positive";
    return x * 2;
  }

  static int checkedWithoutMessage(int x) {
    assert x != 3;
    return x;
  }

  static int checkedCompound(int a, int b) {
    assert a > 0 && b > 0 : a;
    return a + b;
  }

  static int boxing(int x) {
    Integer boxed = x;
    int back = boxed + 1;
    Integer sum = back + boxed;
    Long wide = 5L;
    Double d = 2.5;
    Character c = 'z';
    Boolean flag = x > 0;
    return sum + (int) (long) wide + d.intValue() + c + (flag ? 1 : 0);
  }

  static boolean boxedEquality(Integer a, Integer b) {
    return a.intValue() == b.intValue();
  }

  static int unboxInArithmetic(Integer a, Integer b) {
    return a * b - a;
  }

  public static String run() {
    return new StringBuilder()
        .append(sumArray(new int[] {1, 2, 3, 4})).append('|')
        .append(joinArray(new String[] {"a", "b", "c"})).append('|')
        .append(nestedForEach(new int[][] {{1, 2}, {3}, {}})).append('|')
        .append(forEachWithBreak(new int[] {5, -1, 6, 9, 7}, 9)).append('|')
        .append(forEachLongs(new long[] {2L, 3L, 4L})).append('|')
        .append(checked(4)).append('|')
        .append(checkedWithoutMessage(5)).append('|')
        .append(checkedCompound(2, 3)).append('|')
        .append(boxing(6)).append('|')
        .append(boxedEquality(1000, 1000)).append('|')
        .append(unboxInArithmetic(6, 7))
        .toString();
  }
}
