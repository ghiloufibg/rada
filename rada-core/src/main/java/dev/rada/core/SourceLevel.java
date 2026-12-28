package dev.rada.core;

/**
 * The Java language level the output must stay within: the one the class file was compiled for.
 * Recovering a construct that is newer than that would produce source the original could not have
 * been written in.
 */
public record SourceLevel(int classFileMajorVersion) {
  private static final int JAVA_14 = 58;
  private static final int JAVA_16 = 60;

  public static SourceLevel latest() {
    return new SourceLevel(Integer.MAX_VALUE);
  }

  public boolean supportsSwitchExpressions() {
    return classFileMajorVersion >= JAVA_14;
  }

  public boolean supportsInstanceOfPatterns() {
    return classFileMajorVersion >= JAVA_16;
  }
}
