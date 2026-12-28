package dev.rada.cli;

import dev.rada.core.DecompilerOptions;
import dev.rada.core.RadaException;
import dev.rada.core.RadaVersion;
import dev.rada.reader.ClassBytes;
import dev.rada.reader.ClassInputs;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(
    name = "rada",
    mixinStandardHelpOptions = true,
    description = "Decompiles .class files, directories and jars back to Java source.")
public final class Main implements Callable<Integer> {
  @Parameters(paramLabel = "INPUT", arity = "1..*", description = "class file, directory or jar")
  private List<Path> inputs;

  @Option(
      names = {"-o", "--output"},
      description = "write sources below this directory")
  private Path output;

  @Option(names = "--no-header", description = "omit the version header comment")
  private boolean noHeader;

  @Option(names = "--fail-fast", description = "abort on the first error instead of degrading")
  private boolean failFast;

  public static void main(final String[] args) {
    System.exit(new CommandLine(new Main()).setCommandName("rada").execute(args));
  }

  @Override
  public Integer call() throws IOException {
    final List<ClassBytes> classes = new ArrayList<>();
    try {
      for (final Path input : inputs) {
        classes.addAll(ClassInputs.read(input));
      }
      final DecompilerOptions options = new DecompilerOptions(!noHeader, failFast);
      final Map<String, String> sources = new Decompiler(options).decompile(classes);
      for (final Map.Entry<String, String> e : sources.entrySet()) {
        if (output == null) {
          System.out.println("// ==== " + e.getKey() + " (rada " + RadaVersion.VALUE + ") ====");
          System.out.println(e.getValue());
        } else {
          final Path target = output.resolve(e.getKey());
          Files.createDirectories(target.getParent());
          Files.writeString(target, e.getValue(), StandardCharsets.UTF_8);
        }
      }
      return 0;
    } catch (final RadaException e) {
      System.err.println("rada: " + e.getMessage());
      return 1;
    }
  }
}
