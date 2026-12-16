package dev.cloudeko.artifacts.archive.impl;

import dev.cloudeko.artifacts.file.LocalPath;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * The folder an archive unpacks into, the last stage of its pipeline: it creates each entry the format reads, and
 * refuses one that would leave the folder or go through a symbolic link. Every method blocks.
 *
 * @param folder the folder
 * @param archive the file of the archive, which the errors name
 */
record UnpackFolder(Path folder, Path archive) {

  private static final int OWNER_EXECUTE = 0100;
  private static final String EXECUTABLE_PERMISSIONS = "rwxr-xr-x";
  private static final String FILE_PERMISSIONS = "rw-r--r--";

  void createDirectory(String name) throws IOException {
    Files.createDirectories(resolve(name));
  }

  /**
   * @param content the bytes of the file, read to their end
   * @param mode the Unix mode of the entry, whose owner executable bit makes the file executable
   */
  void createFile(String name, InputStream content, int mode) throws IOException {
    Path entry = resolve(name);
    Files.createDirectories(entry.getParent());
    Files.copy(content, entry, StandardCopyOption.REPLACE_EXISTING);
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      Files.getFileAttributeView(entry, PosixFileAttributeView.class).setPermissions(
          PosixFilePermissions.fromString((mode & OWNER_EXECUTE) != 0 ? EXECUTABLE_PERMISSIONS : FILE_PERMISSIONS));
    }
  }

  /**
   * @param target the name of the entry it links to, which is not a symbolic link
   */
  void createHardLink(String name, String target) throws IOException {
    Path entry = resolve(name);
    Path existing = resolve(target);
    if (Files.isSymbolicLink(existing)) {
      throw new UnpackException(archive, name, "is a hard link to the symbolic link '" + target + "'", null);
    }
    Files.createDirectories(entry.getParent());
    Files.deleteIfExists(entry);
    Files.createLink(entry, existing);
  }

  /**
   * @param target the relative path the link points at, which stays in the folder
   */
  void createSymbolicLink(String name, String target) throws IOException {
    Path entry = resolve(name);
    Path link;
    try {
      link = Path.of(target);
    } catch (InvalidPathException e) {
      throw new UnpackException(archive, name, "links to '" + target + "', which is not a path on this platform", e);
    }
    if (link.getRoot() != null || !entry.getParent().resolve(link).normalize().startsWith(folder.normalize())) {
      throw new UnpackException(archive, name, "links to '" + target + "', which leaves its folder", null);
    }
    boolean afterName = false;
    for (Path part : link) {
      if (part.toString().equals("..") && afterName) {
        throw new UnpackException(archive, name, "links to '" + target + "', which has '..' after a name", null);
      }
      afterName |= !part.toString().equals("..") && !part.toString().equals(".");
    }
    Files.createDirectories(entry.getParent());
    Files.deleteIfExists(entry);
    try {
      Files.createSymbolicLink(entry, link);
    } catch (IOException | UnsupportedOperationException e) {
      throw new UnpackException(archive, name, "is a symbolic link, which cannot be created: " + e.getMessage(), e);
    }
  }

  /**
   * @return the path of an entry, which is a {@link LocalPath} below the folder and below no symbolic link
   */
  private Path resolve(String name) throws IOException {
    Path entry;
    try {
      entry = new LocalPath(name).toPath(folder);
    } catch (IllegalArgumentException e) {
      throw new UnpackException(archive, name, "leaves its folder", e);
    }
    Path root = folder.normalize();
    for (Path parent = entry.getParent(); parent.startsWith(root) && !parent.equals(root); parent = parent.getParent()) {
      if (Files.isSymbolicLink(parent)) {
        throw new UnpackException(archive, name, "is below the symbolic link '"
            + root.relativize(parent).toString().replace('\\', '/') + "'", null);
      }
    }
    return entry;
  }
}
