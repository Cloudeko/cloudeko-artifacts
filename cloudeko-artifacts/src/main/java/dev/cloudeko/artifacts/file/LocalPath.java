package dev.cloudeko.artifacts.file;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * A path from outside the service that names a file or folder below a folder, such as the name of an entry of an
 * archive. It is not empty, not absolute, without a root such as {@code C:}, and never above its folder, however
 * {@code ..} moves in it. {@code .} names the folder
 * itself. Whether the file exists is not checked.
 * <p>
 * The constructor fails with an {@link IllegalArgumentException} naming the path when it is empty, has a root, leaves
 * its folder, or is not a path on this platform, such as {@code a:b} on Windows. Two local paths are equal when their
 * text is.
 *
 * @param text the path as it was given, with {@code /} between its parts, or {@code \} on Windows
 */
public record LocalPath(String text) {

  public LocalPath {
    Objects.requireNonNull(text, "text");
    if (text.isEmpty()) {
      throw new IllegalArgumentException("Path '' is empty.");
    }
    Path path;
    try {
      path = Path.of(text);
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException("Path '" + text + "' is not a path on this platform: " + e.getReason() + ".",
          e);
    }
    if (path.getRoot() != null) {
      throw new IllegalArgumentException("Path '" + text + "' starts at a root, but it must be below its folder.");
    }
    if (path.normalize().startsWith("..")) {
      throw new IllegalArgumentException("Path '" + text + "' leaves its folder.");
    }
  }

  /**
   * Returns the path below a folder.
   *
   * @param folder the folder
   * @return the path in the folder, without {@code .} and {@code ..}
   */
  public Path toPath(Path folder) {
    return folder.resolve(text).normalize();
  }

  @Override
  public String toString() {
    return text;
  }
}
