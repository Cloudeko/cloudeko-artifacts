package dev.cloudeko.artifacts.archive.internal;

import dev.cloudeko.artifacts.archive.impl.GzipCompression;
import dev.cloudeko.artifacts.archive.impl.TarArchive;
import dev.cloudeko.artifacts.archive.impl.XzCompression;
import dev.cloudeko.artifacts.archive.impl.ZipArchive;
import dev.cloudeko.artifacts.file.LocalPath;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * A downloaded archive, unpacked into a folder. It reads its file as a pipeline: the bytes of the file, then a
 * decompression when the format has one, then the entries of the format.
 *
 * <h2><a id="kinds">Kinds</a></h2>
 *
 * <p>
 * The kind of an archive comes from the end of its file name, without regard to case:
 * <ul>
 * <li>{@code .tar.gz} and {@code .tgz}: a tar compressed with gzip
 * <li>{@code .tar.xz} and {@code .txz}: a tar compressed with xz
 * <li>{@code .zip}: a zip
 * </ul>
 * A file of any other name is not an archive and is stored as it is, so a {@code .jar}, which is a zip, stays one file.
 *
 * <h2><a id="entries">Entries</a></h2>
 *
 * <p>
 * An unpacked file gets {@code rwxr-xr-x} when its entry has the executable bit of its owner, and {@code rw-r--r--}
 * otherwise, on a file system with POSIX permissions. Its owner is the user of the service. A later entry with the name
 * of an earlier one replaces it.
 *
 * <p>
 * A symbolic link is created as it is in the archive, so it still works once the folder moves. Its target must be a
 * relative path that stays in the folder: some {@code ..} first, then names. That way a link never leads out of the
 * folder, even through another link. No entry is written below a symbolic link, and no hard link is made to one. On
 * Windows, a symbolic link needs a user that may create one.
 *
 * <h2><a id="threads">Threads</a></h2>
 *
 * <p>
 * Unpacking blocks, so it runs on a worker thread.
 */
public sealed interface Archive permits TarArchive, ZipArchive {

  /**
   * Creates the archive of a file, by the end of its name.
   *
   * @param file the downloaded file
   * @return the archive, or empty when the file is not an archive
   */
  static Optional<Archive> create(Path file) {
    String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
    if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
      return Optional.of(new TarArchive(file, new GzipCompression()));
    }
    if (name.endsWith(".tar.xz") || name.endsWith(".txz")) {
      return Optional.of(new TarArchive(file, new XzCompression()));
    }
    if (name.endsWith(".zip")) {
      return Optional.of(new ZipArchive(file));
    }
    return Optional.empty();
  }

  /**
   * Unpacks the folders, files and links of the archive into a folder, on the calling thread. An entry that the
   * archive cannot hold fails the whole archive. What was unpacked before it stays, for the caller to delete.
   *
   * @param folder an empty folder
   * @throws IOException when the archive cannot be read, or naming the entry when its path or the target of its link
   * is not a {@link LocalPath}, its symbolic link leaves the folder, it is below a symbolic link, it is a hard link to
   * a symbolic link, or it is neither a folder, a file nor a link
   */
  void unpack(Path folder) throws IOException;
}
