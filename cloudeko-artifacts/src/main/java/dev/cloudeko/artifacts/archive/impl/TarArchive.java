package dev.cloudeko.artifacts.archive.impl;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

/**
 * A compressed tar. A folder, a file, a symbolic link and a hard link are unpacked. A device or a named pipe fails the
 * archive.
 *
 * @param file the file of the archive
 * @param compression the compression of the tar
 */
public record TarArchive(Path file, Compression compression) implements Archive {

  @Override
  public void unpack(Path folder) throws IOException {
    UnpackFolder target = new UnpackFolder(folder, file);
    try (InputStream compressed = new BufferedInputStream(Files.newInputStream(file));
        TarArchiveInputStream entries = new TarArchiveInputStream(compression.decompress(compressed))) {
      for (TarArchiveEntry entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
        String name = entry.getName();
        if (entry.isDirectory()) {
          target.createDirectory(name);
        } else if (entry.isSymbolicLink()) {
          target.createSymbolicLink(name, entry.getLinkName());
        } else if (entry.isLink()) {
          target.createHardLink(name, entry.getLinkName());
        } else if (entry.isFile() && !entry.isCharacterDevice() && !entry.isBlockDevice() && !entry.isFIFO()) {
          target.createFile(name, entries, entry.getMode());
        } else {
          throw new UnpackException(file, name, "is not a folder, a file or a link", null);
        }
      }
    }
  }
}
