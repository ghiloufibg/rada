import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

public class Fixture {
  enum Level {
    LOW,
    HIGH
  }

  @Retention(RetentionPolicy.RUNTIME)
  @Target({ElementType.TYPE, ElementType.METHOD, ElementType.FIELD})
  @interface Info {
    String value() default "none";

    int priority() default 5;

    Level level() default Level.LOW;

    Class<?> type() default Object.class;

    String[] tags() default {};

    long big() default 10000000000L;

    char letter() default 'x';

    boolean flag() default false;

    double ratio() default 1.5;
  }

  @Retention(RetentionPolicy.RUNTIME)
  @interface Marker {}

  @Retention(RetentionPolicy.RUNTIME)
  @interface Holder {
    Info[] infos();

    Info single() default @Info("inner");
  }

  @Info(
      value = "on-class",
      priority = 9,
      level = Level.HIGH,
      type = String.class,
      tags = {"a", "b"},
      big = 7L,
      letter = 'q',
      flag = true,
      ratio = 2.25)
  static class Annotated {
    @Marker
    @Info("field")
    public int count;

    @Info
    public void plain() {}

    @Holder(infos = {@Info("one"), @Info(value = "two", priority = 2)})
    public void holder() {}

    @Deprecated
    public void old() {}
  }

  private static String describe(Info i) {
    return new StringBuilder()
        .append(i.value()).append(',').append(i.priority()).append(',').append(i.level()).append(',')
        .append(i.type().getSimpleName()).append(',').append(Arrays.toString(i.tags())).append(',')
        .append(i.big()).append(',').append(i.letter()).append(',').append(i.flag()).append(',')
        .append(i.ratio())
        .toString();
  }

  public static String run() throws Exception {
    StringBuilder sb = new StringBuilder();
    sb.append(describe(Annotated.class.getAnnotation(Info.class))).append('|');
    Field field = Annotated.class.getField("count");
    sb.append(field.isAnnotationPresent(Marker.class)).append(describe(field.getAnnotation(Info.class))).append('|');
    Method plain = Annotated.class.getMethod("plain");
    sb.append(describe(plain.getAnnotation(Info.class))).append('|');
    Holder holder = Annotated.class.getMethod("holder").getAnnotation(Holder.class);
    sb.append(holder.infos().length).append(describe(holder.infos()[1])).append(describe(holder.single())).append('|');
    sb.append(Annotated.class.getMethod("old").isAnnotationPresent(Deprecated.class)).append('|');
    sb.append(Info.class.isAnnotation()).append(Info.class.getAnnotation(Retention.class).value());
    return sb.toString();
  }
}
