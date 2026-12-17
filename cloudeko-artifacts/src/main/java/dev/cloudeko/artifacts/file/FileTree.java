package dev.cloudeko.artifacts.file;

import dev.cloudeko.artifacts.api.Digest;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * A file, or a folder and everything below it. Every method blocks. A walk never
 * follows a symbolic link.
 *
 * @param root the file or folder
 */
public record FileTree(Path root) {

  private static final boolean HAS_POSIX_PERMISSIONS = FileSystems.getDefault().supportedFileAttributeViews()
      .contains("posix");
  private static final String READ_ONLY_PERMISSIONS = "r--r--r--";
  private static final String READ_ONLY_EXECUTABLE_PERMISSIONS = "r-xr-xr-x";
  private static final String WRITABLE_FOLDER_PERMISSIONS = "rwxr-xr-x";
  private static final String READ_ONLY_ATTRIBUTE = "dos:readonly";

  /**
   * Computes the digest. The digest of a file is the SHA-256 of its bytes. The digest of a folder is the SHA-256 of a
   * line for each file in it, sorted by path: the path below the folder with {@code /} between its parts, a zero byte,
   * the hex SHA-256 of the file, and a newline.
   *
   * @return the digest
   * @throws IOException when a file cannot be read
   */
  public Digest computeDigest() throws IOException {
    if (!Files.isDirectory(root)) {
      return new Digest(computeSha256(root));
    }
    MessageDigest folderDigest = createSha256();
    for (Path file : listFiles()) {
      folderDigest.update(root.relativize(file).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
      folderDigest.update((byte) 0);
      folderDigest.update(new Digest(computeSha256(file)).getHex().getBytes(StandardCharsets.UTF_8));
      folderDigest.update((byte) '\n');
    }
    return new Digest(folderDigest.digest());
  }

  /**
   * @return the bytes of every file
   * @throws IOException when a file cannot be read
   */
  public long computeSize() throws IOException {
    long size = 0;
    for (Path file : listFiles()) {
      size += Files.size(file);
    }
    return size;
  }

  /**
   * Takes the write permission away. With POSIX permissions it takes it from every file and folder, and keeps the
   * executable bit of a file. On Windows it sets the read-only attribute of every file, as a folder has none that
   * keeps files out of it.
   *
   * @throws IOException when a permission or an attribute cannot be set
   */
  public void makeReadOnly() throws IOException {
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.filter(path -> !Files.isSymbolicLink(path)).toList()) {
        if (HAS_POSIX_PERMISSIONS) {
          boolean executable = Files.isDirectory(path) || Files.getPosixFilePermissions(path).contains(
              PosixFilePermission.OWNER_EXECUTE);
          Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(executable
              ? READ_ONLY_EXECUTABLE_PERMISSIONS
              : READ_ONLY_PERMISSIONS));
        } else if (Files.isRegularFile(path)) {
          Files.setAttribute(path, READ_ONLY_ATTRIBUTE, true);
        }
      }
    }
  }

  /**
   * Deletes the file or folder, a read-only one too, and does nothing when it does not exist.
   *
   * @throws IOException when a file cannot be deleted
   */
  public void delete() throws IOException {
    if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    List<Path> paths;
    try (Stream<Path> walk = Files.walk(root)) {
      paths = walk.sorted(Comparator.reverseOrder()).toList();
    }
    for (Path path : paths) {
      if (HAS_POSIX_PERMISSIONS && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(WRITABLE_FOLDER_PERMISSIONS));
      } else if (!HAS_POSIX_PERMISSIONS && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        Files.setAttribute(path, READ_ONLY_ATTRIBUTE, false, LinkOption.NOFOLLOW_LINKS);
      }
    }
    for (Path path : paths) {
      Files.delete(path);
    }
  }

  private List<Path> listFiles() throws IOException {
    try (Stream<Path> paths = Files.walk(root)) {
      return paths.filter(Files::isRegularFile).sorted().toList();
    }
  }

  private byte[] computeSha256(Path file) throws IOException {
    MessageDigest sha256 = createSha256();
    try (InputStream input = new DigestInputStream(Files.newInputStream(file), sha256)) {
      input.transferTo(OutputStream.nullOutputStream());
    }
    return sha256.digest();
  }

  private MessageDigest createSha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
