package dev.rada.corpus;

import dev.rada.cli.Decompiler;
import dev.rada.core.DecompilerOptions;
import dev.rada.reader.ClassInputs;
import java.nio.file.Path;
import java.util.Map;

final class RadaDecompiler implements RoundTrip.TestDecompiler {
  private final DecompilerOptions options;

  RadaDecompiler() {
    this(DecompilerOptions.defaults().withoutHeader());
  }

  RadaDecompiler(final DecompilerOptions options) {
    this.options = options;
  }

  @Override
  public Map<String, String> decompile(final Path classesDir) {
    return new Decompiler(options).decompile(ClassInputs.read(classesDir));
  }
}
