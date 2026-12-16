package dev.cloudeko.artifacts.store.impl;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.file.AtomicFile;
import dev.cloudeko.artifacts.store.internal.ReferenceName;
import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.FileSystem;
import io.vertx.core.file.FileSystemException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The references of the store, kept in memory and in the file {@code references}: a line for each reference, its name,
 * a space and its digest, sorted by name. Each change writes the whole file once the write before it has completed. It
 * is used on one Vert.x context only.
 */
final class ReferenceFile {

  private final AtomicFile file;
  private final Map<String, Digest> digestByName = new TreeMap<>();
  private Future<Void> lastWrite = Future.succeededFuture();

  ReferenceFile(FileSystem fileSystem, Path file) {
    this.file = new AtomicFile(fileSystem, file);
  }

  /**
   * Reads the file, when it exists.
   *
   * @return done, or a {@link FileSystemException} naming the file when it cannot be read or has a line that is not a
   * reference
   */
  Future<Void> load() {
    return file.read()
        .<Void> map(content -> {
          for (String line : content.toString().lines().toList()) {
            String[] parts = line.split(" ", 2);
            digestByName.put(new ReferenceName(parts[0]).text(), new Digest(parts.length == 2 ? parts[1] : ""));
          }
          return null;
        })
        .recover(failure -> Future.failedFuture(new FileSystemException("References file '" + file.file()
            + "' cannot be read: " + failure.getMessage(), failure)));
  }

  /**
   * Points a reference at a digest, and replaces where it pointed before.
   *
   * @return done once the file is written
   */
  Future<Void> set(ReferenceName name, Digest digest) {
    digestByName.put(name.text(), digest);
    return write();
  }

  /**
   * Deletes a reference, and does nothing when it does not exist.
   *
   * @return done once the file is written
   */
  Future<Void> delete(ReferenceName name) {
    return digestByName.remove(name.text()) == null ? Future.succeededFuture() : write();
  }

  /**
   * @param prefix the start of the names, or empty for every reference
   * @return the references whose name starts with the prefix, sorted by name
   */
  List<Reference> list(String prefix) {
    return digestByName.entrySet().stream()
        .filter(entry -> entry.getKey().startsWith(prefix))
        .map(entry -> Reference.newBuilder().setName(entry.getKey()).setDigest(entry.getValue().text()).build())
        .toList();
  }

  /**
   * @return whether a reference names the digest
   */
  boolean contains(Digest digest) {
    return digestByName.containsValue(digest);
  }

  private Future<Void> write() {
    Buffer content = Buffer.buffer();
    digestByName.forEach((name, digest) -> content.appendString(name + " " + digest.text() + "\n"));
    lastWrite = lastWrite.transform(_ -> file.write(content));
    return lastWrite;
  }
}
