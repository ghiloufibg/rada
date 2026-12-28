package dev.rada.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.api.OutputSinkFactory;
import org.benf.cfr.reader.api.SinkReturns;

final class CfrDecompiler implements RoundTrip.TestDecompiler {
  @Override
  public Map<String, String> decompile(final Path classesDir) {
    final Map<String, String> sources = new TreeMap<>();
    final OutputSinkFactory sinks =
        new OutputSinkFactory() {
          @Override
          public List<SinkClass> getSupportedSinks(
              final SinkType sinkType, final Collection<SinkClass> available) {
            return sinkType == SinkType.JAVA ? List.of(SinkClass.DECOMPILED) : List.of();
          }

          @Override
          @SuppressWarnings("unchecked")
          public <T> Sink<T> getSink(final SinkType sinkType, final SinkClass sinkClass) {
            if (sinkType == SinkType.JAVA && sinkClass == SinkClass.DECOMPILED) {
              return value -> {
                final SinkReturns.Decompiled decompiled = (SinkReturns.Decompiled) value;
                final String pkg = decompiled.getPackageName();
                final String path =
                    (pkg.isEmpty() ? "" : pkg.replace('.', '/') + "/")
                        + decompiled.getClassName()
                        + ".java";
                sources.put(path, decompiled.getJava());
              };
            }
            return ignored -> {};
          }
        };
    final CfrDriver driver =
        new CfrDriver.Builder().withOptions(Map.of("silent", "true")).withOutputSink(sinks).build();
    try (final Stream<Path> walk = Files.walk(classesDir)) {
      driver.analyse(
          walk.filter(p -> p.toString().endsWith(".class")).map(Path::toString).toList());
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    return sources;
  }
}
