import java.util.concurrent.TimeUnit;

public class Fixture {
  static long nanos(TimeUnit unit, long amount) {
    switch (unit) {
      case NANOSECONDS:
        return amount;
      case MICROSECONDS:
        return amount * 1000L;
      case MILLISECONDS:
        return amount * 1000000L;
      default:
        return -1L;
    }
  }

  static String kind(Thread.State state) {
    String r = "other";
    switch (state) {
      case NEW:
        r = "new";
        break;
      case RUNNABLE:
      case BLOCKED:
        r = "active";
        break;
      case TERMINATED:
        r = "done";
    }
    return r;
  }

  static int fallThrough(TimeUnit unit) {
    int n = 0;
    switch (unit) {
      case SECONDS:
        n += 1;
      case MINUTES:
        n += 10;
        break;
      case HOURS:
        n = 100;
        break;
      default:
        n = -5;
    }
    return n;
  }

  public static String run() {
    return new StringBuilder()
        .append(nanos(TimeUnit.NANOSECONDS, 3)).append(',').append(nanos(TimeUnit.MICROSECONDS, 3)).append(',')
        .append(nanos(TimeUnit.MILLISECONDS, 3)).append(',').append(nanos(TimeUnit.DAYS, 3)).append('|')
        .append(kind(Thread.State.NEW)).append(kind(Thread.State.BLOCKED)).append(kind(Thread.State.RUNNABLE))
        .append(kind(Thread.State.TERMINATED)).append(kind(Thread.State.WAITING)).append('|')
        .append(fallThrough(TimeUnit.SECONDS)).append(',').append(fallThrough(TimeUnit.MINUTES)).append(',')
        .append(fallThrough(TimeUnit.HOURS)).append(',').append(fallThrough(TimeUnit.DAYS))
        .toString();
  }
}
