package dev.cloudeko.artifacts.file;

import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.CopyOptions;
import io.vertx.core.file.FileSystem;
import java.nio.file.Path;

/**
 * A file the service writes whole: it writes the new content beside the file, then moves it over the file in one
 * move, so a crash leaves the old content or the new, never a part. Two writes of one file never run at the same time:
 * the caller waits for one before it starts the next.
 *
 * @param fileSystem the file system of Vert.x
 * @param file the file
 */
public record AtomicFile(FileSystem fileSystem, Path file) {

  /**
   * Writes the file. Its folder exists.
   *
   * @param content the new content
   * @return done once the file has the new content
   */
  public Future<Void> write(Buffer content) {
    String next = file.resolveSibling(file.getFileName() + ".next").toString();
    return fileSystem.writeFile(next, content)
        .compose(_ -> fileSystem.move(next, file.toString(), new CopyOptions().setAtomicMove(true)
            .setReplaceExisting(true)));
  }

  /**
   * @return the content, or an empty buffer when the file does not exist
   */
  public Future<Buffer> read() {
    return fileSystem.exists(file.toString())
        .compose(exists -> exists ? fileSystem.readFile(file.toString()) : Future.succeededFuture(Buffer.buffer()));
  }
}
