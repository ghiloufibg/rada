public class Fixture {
  static int sumWhile(int n) {
    int i = 0;
    int sum = 0;
    while (i < n) {
      sum += i;
      i++;
    }
    return sum;
  }

  static int sumFor(int n) {
    int sum = 0;
    for (int i = 1; i <= n; i++) {
      sum += i * i;
    }
    return sum;
  }

  static int doWhile(int n) {
    int count = 0;
    do {
      n = n / 2;
      count++;
    } while (n > 0);
    return count;
  }

  static int infinite(int limit) {
    int i = 0;
    while (true) {
      i += 3;
      if (i > limit) {
        break;
      }
    }
    return i;
  }

  static int breakContinue(int n) {
    int sum = 0;
    for (int i = 0; i < n; i++) {
      if (i % 2 == 0) {
        continue;
      }
      if (i > 15) {
        break;
      }
      sum += i;
    }
    return sum;
  }

  static int nested(int n) {
    int count = 0;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < i; j++) {
        count += j;
      }
    }
    return count;
  }

  static int labelledBreak(int n) {
    int found = -1;
    outer:
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        if (i * j == 12) {
          found = i * 100 + j;
          break outer;
        }
      }
    }
    return found;
  }

  static int labelledContinue(int n) {
    int count = 0;
    outer:
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        if (j > i) {
          continue outer;
        }
        count++;
      }
    }
    return count;
  }

  static int whileWithEarlyReturn(int[] values, int target) {
    int i = 0;
    while (i < values.length) {
      if (values[i] == target) {
        return i;
      }
      i++;
    }
    return -1;
  }

  static int arraySum(int[] values) {
    int total = 0;
    for (int i = 0; i < values.length; i++) {
      total += values[i];
    }
    return total;
  }

  static long factorial(int n) {
    long r = 1;
    for (int i = 2; i <= n; i++) {
      r *= i;
    }
    return r;
  }

  static int collatz(int n) {
    int steps = 0;
    while (n != 1) {
      if (n % 2 == 0) {
        n = n / 2;
      } else {
        n = 3 * n + 1;
      }
      steps++;
    }
    return steps;
  }

  static int countdown(int n) {
    int total = 0;
    for (int i = n; i > 0; i -= 2) {
      total += i;
    }
    return total;
  }

  static boolean isPrime(int n) {
    if (n < 2) {
      return false;
    }
    for (int d = 2; d * d <= n; d++) {
      if (n % d == 0) {
        return false;
      }
    }
    return true;
  }

  static int whileComplexCondition(int a, int b) {
    int steps = 0;
    while (a > 0 && b > 0) {
      a--;
      b -= 2;
      steps++;
    }
    return steps;
  }

  static int forTwoVariables() {
    int total = 0;
    for (int i = 0, j = 10; i < j; i++, j--) {
      total += j - i;
    }
    return total;
  }

  public static String run() {
    return new StringBuilder()
        .append(sumWhile(10)).append(',')
        .append(sumFor(5)).append(',')
        .append(doWhile(100)).append(',')
        .append(infinite(10)).append(',')
        .append(breakContinue(30)).append(',')
        .append(nested(6)).append(',')
        .append(labelledBreak(10)).append(',')
        .append(labelledContinue(5)).append(',')
        .append(whileWithEarlyReturn(new int[] {4, 8, 15, 16}, 15)).append(whileWithEarlyReturn(new int[] {1}, 9)).append(',')
        .append(arraySum(new int[] {1, 2, 3, 4})).append(',')
        .append(factorial(10)).append(',')
        .append(collatz(27)).append(',')
        .append(countdown(9)).append(',')
        .append(isPrime(97)).append(isPrime(91)).append(isPrime(1)).append(',')
        .append(whileComplexCondition(10, 7)).append(',')
        .append(forTwoVariables())
        .toString();
  }
}
