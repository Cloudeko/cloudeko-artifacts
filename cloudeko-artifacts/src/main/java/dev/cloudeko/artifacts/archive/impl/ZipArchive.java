package dev.cloudeko.artifacts.archive.impl;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collections;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

/**
 * A zip. It is read through its central directory at the end of the file, which lists its entries. A folder and a
 * file are unpacked. A file keeps the executable bit of the Unix mode that a zip written on Unix has. A symbolic link,
 * which a zip written on Unix marks in its mode, is unpacked as a symbolic link.
 *
 * @param file the file of the archive
 */
public record ZipArchive(Path file) implements Archive {

  @Override
  public void unpack(Path folder) throws IOException {
    UnpackFolder target = new UnpackFolder(folder, file);
    try (ZipFile zip = ZipFile.builder().setPath(file).get()) {
      for (ZipArchiveEntry entry : Collections.list(zip.getEntries())) {
        String name = entry.getName();
        if (entry.isDirectory()) {
          target.createDirectory(name);
        } else if (entry.isUnixSymlink()) {
          target.createSymbolicLink(name, zip.getUnixSymlink(entry));
        } else {
          try (InputStream content = zip.getInputStream(entry)) {
            target.createFile(name, content, entry.getUnixMode());
          }
        }
      }
    }
  }
}
