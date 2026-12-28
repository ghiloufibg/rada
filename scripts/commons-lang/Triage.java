import java.nio.file.*; import java.util.*; import java.util.regex.*;
/** Compares the failing tests of two JUnit XML reports and groups the new failures. */
public class Triage {
  record R(String test, String message) {}
  static Map<String,R> failed(String dir) throws Exception {
    String xml = Files.readString(Path.of(dir, "TEST-junit-jupiter.xml"));
    Map<String,R> out = new LinkedHashMap<>();
    Matcher m = Pattern.compile("<testcase name=\"([^\"]*)\" classname=\"([^\"]*)\"[^>]*?(/>|>(.*?)</testcase>)", Pattern.DOTALL).matcher(xml);
    while (m.find()) {
      String body = m.group(4);
      if (body != null && (body.contains("<failure") || body.contains("<error"))) {
        Matcher msg = Pattern.compile("message=\"([^\"]*)\"").matcher(body);
        out.put(m.group(2) + "#" + m.group(1), new R(m.group(2), msg.find() ? msg.group(1) : ""));
      }
    }
    return out;
  }
  public static void main(String[] a) throws Exception {
    var base = failed("reports_base"); var over = failed("reports_overlay");
    var fresh = new LinkedHashMap<String,R>(over); fresh.keySet().removeAll(base.keySet());
    System.out.println("base failed=" + base.size() + " overlay failed=" + over.size() + " new=" + fresh.size());
    var byClass = new TreeMap<String,Integer>(); var byMsg = new TreeMap<String,Integer>();
    for (var e : fresh.entrySet()) { byClass.merge(e.getValue().test(), 1, Integer::sum);
      String msg = e.getValue().message().replaceAll("[0-9]+","N"); byMsg.merge(msg.length()>130?msg.substring(0,130):msg, 1, Integer::sum); }
    System.out.println("-- by test class"); byClass.entrySet().stream().sorted((x,y)->y.getValue()-x.getValue()).limit(25).forEach(e -> System.out.printf("%5d %s%n", e.getValue(), e.getKey()));
    System.out.println("-- by message"); byMsg.entrySet().stream().sorted((x,y)->y.getValue()-x.getValue()).limit(14).forEach(e -> System.out.printf("%5d %s%n", e.getValue(), e.getKey()));
  }
}
