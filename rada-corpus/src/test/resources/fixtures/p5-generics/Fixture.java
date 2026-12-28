import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class Fixture {
  static class Box<T> {
    private T value;

    Box(T value) {
      this.value = value;
    }

    T get() {
      return value;
    }

    void set(T v) {
      value = v;
    }

    <R> Box<R> map(Function<T, R> f) {
      return new Box<R>(f.apply(value));
    }
  }

  static class Pair<A extends Comparable<A>, B> {
    final A first;
    final B second;

    Pair(A first, B second) {
      this.first = first;
      this.second = second;
    }

    int compareFirst(Pair<A, ?> other) {
      return first.compareTo(other.first);
    }
  }

  static class Stack<E> {
    private Object[] items = new Object[4];
    private int size;

    void push(E e) {
      if (size == items.length) {
        Object[] bigger = new Object[size * 2];
        for (int i = 0; i < size; i++) {
          bigger[i] = items[i];
        }
        items = bigger;
      }
      items[size++] = e;
    }

    @SuppressWarnings("unchecked")
    E pop() {
      return (E) items[--size];
    }

    boolean isEmpty() {
      return size == 0;
    }
  }

  static <T extends Comparable<T>> T max(List<T> items) {
    T best = items.get(0);
    for (T item : items) {
      if (item.compareTo(best) > 0) {
        best = item;
      }
    }
    return best;
  }

  static <K, V> Map<K, List<V>> group(List<V> values, Function<V, K> key) {
    Map<K, List<V>> result = new HashMap<K, List<V>>();
    for (V v : values) {
      K k = key.apply(v);
      List<V> bucket = result.get(k);
      if (bucket == null) {
        bucket = new ArrayList<V>();
        result.put(k, bucket);
      }
      bucket.add(v);
    }
    return result;
  }

  static int sum(Collection<? extends Number> numbers) {
    int total = 0;
    for (Number n : numbers) {
      total += n.intValue();
    }
    return total;
  }

  static <T> void fill(List<? super T> target, T item, int count) {
    for (int i = 0; i < count; i++) {
      target.add(item);
    }
  }

  static String joinAll(List<String> parts) {
    StringBuilder sb = new StringBuilder();
    for (String p : parts) {
      sb.append(p).append(';');
    }
    Iterator<String> it = parts.iterator();
    while (it.hasNext()) {
      sb.append(it.next().length());
    }
    return sb.toString();
  }

  static <T> T firstOrDefault(List<T> items, T fallback) {
    return items.isEmpty() ? fallback : items.get(0);
  }

  public static String run() {
    Box<String> box = new Box<String>("hello");
    Box<Integer> length = box.map(s -> s.length());
    Stack<String> stack = new Stack<String>();
    stack.push("a");
    stack.push("b");
    stack.push("c");
    stack.push("d");
    stack.push("e");
    List<Object> sink = new ArrayList<Object>();
    fill(sink, "x", 3);
    List<Integer> numbers = new ArrayList<Integer>();
    numbers.add(4);
    numbers.add(9);
    numbers.add(2);
    List<String> words = new ArrayList<String>();
    words.add("pear");
    words.add("apple");
    words.add("fig");
    return new StringBuilder()
        .append(box.get()).append(length.get()).append('|')
        .append(stack.pop()).append(stack.pop()).append(stack.isEmpty()).append('|')
        .append(max(numbers)).append(max(words)).append('|')
        .append(group(words, s -> s.length()).get(4)).append('|')
        .append(sum(numbers)).append(sink.size()).append('|')
        .append(new Pair<String, Integer>("b", 1).compareFirst(new Pair<String, String>("a", "z"))).append('|')
        .append(joinAll(words)).append('|')
        .append(firstOrDefault(new ArrayList<String>(), "none"))
        .toString();
  }
}
