package dev.cloudeko.artifacts.api;

import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The SHA-256 digest of an artifact, written {@code sha256:<64 lowercase hex>}, as the {@code checksum} of an
 * {@code HttpSource} and the {@code digest} of an {@code Artifact} have it. Two digests are equal when their text is.
 * <p>
 * The constructor from text fails with an {@link IllegalArgumentException} naming the text when it is not in that
 * form, uppercase hex included. The constructor from bytes takes the 32 bytes of a SHA-256 hash, and fails with an
 * {@link IllegalArgumentException} when it has another length.
 *
 * @param text the digest as it is written
 */
public record Digest(String text) {

  private static final String ALGORITHM_PREFIX = "sha256:";
  private static final Pattern TEXT_PATTERN = Pattern.compile("sha256:[0-9a-f]{64}");

  public Digest {
    Objects.requireNonNull(text, "text");
    if (!TEXT_PATTERN.matcher(text).matches()) {
      throw new IllegalArgumentException("Digest '" + text + "' is not 'sha256:' and 64 lowercase hex digits.");
    }
  }

  public Digest(byte[] sha256) {
    this(ALGORITHM_PREFIX + HexFormat.of().formatHex(sha256));
  }

  /**
   * @return the 64 hex digits without {@code sha256:}, the name of the folder of the artifact
   */
  public String getHex() {
    return text.substring(ALGORITHM_PREFIX.length());
  }

  @Override
  public String toString() {
    return text;
  }
}
