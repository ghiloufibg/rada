package dev.rada.core;

public class RadaTypeInferenceException extends RadaException {
  public RadaTypeInferenceException(final String message) {
    super(message);
  }

  public RadaTypeInferenceException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
