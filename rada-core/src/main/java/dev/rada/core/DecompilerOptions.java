package dev.rada.core;

public record DecompilerOptions(boolean includeHeader, boolean failFast) {
  public static DecompilerOptions defaults() {
    return new DecompilerOptions(true, false);
  }

  public DecompilerOptions withoutHeader() {
    return new DecompilerOptions(false, failFast);
  }

  public DecompilerOptions withFailFast() {
    return new DecompilerOptions(includeHeader, true);
  }
}
