package dev.rada.core;

public class RadaPrintException extends RadaException {
  public RadaPrintException(final String message) {
    super(message);
  }

  public RadaPrintException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
