package dev.cloudeko.artifacts.store.internal;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The name of a reference, such as {@code agent/runtime/jdk-25}: 1 to 253 letters, digits, {@code .}, {@code _},
 * {@code -} and {@code /}, starting with a letter or a digit. The constructor fails with an
 * {@link IllegalArgumentException} naming the text when it is not one.
 *
 * @param text the name
 */
public record ReferenceName(String text) {

  private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,252}");

  public ReferenceName {
    Objects.requireNonNull(text, "text");
    if (!NAME_PATTERN.matcher(text).matches()) {
      throw new IllegalArgumentException("Reference '" + text + "' is not 1 to 253 letters, digits, '.', '_', '-' "
          + "and '/', starting with a letter or a digit.");
    }
  }
}
