package dev.cloudeko.artifacts.archive.impl;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Why an entry of an archive cannot be unpacked, with a message that names the entry and the archive.
 */
final class UnpackException extends IOException {

  UnpackException(Path archive, String entry, String problem, Throwable cause) {
    super("Entry '" + entry + "' of archive '" + archive + "' " + problem + ".", cause);
  }
}
