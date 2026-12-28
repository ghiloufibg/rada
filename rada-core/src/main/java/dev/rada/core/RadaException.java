package dev.rada.core;

public class RadaException extends RuntimeException {
  public RadaException(final String message) {
    super(message);
  }

  public RadaException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
