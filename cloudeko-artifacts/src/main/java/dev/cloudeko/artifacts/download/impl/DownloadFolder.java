package dev.cloudeko.artifacts.download.impl;

import com.google.protobuf.InvalidProtocolBufferException;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.file.AtomicFile;
import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.FileSystem;
import io.vertx.core.file.FileSystemException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/**
 * The files of the downloads, {@code downloads/<id>.pb}, each a {@link Download} message. Each write and delete starts
 * once the one before it has completed, so the file of a download has its last change. It is used on one Vert.x
 * context only.
 */
final class DownloadFolder {

  private static final System.Logger LOGGER = System.getLogger(DownloadFolder.class.getName());

  private final FileSystem fileSystem;
  private final Path folder;
  private Future<Void> lastWrite = Future.succeededFuture();

  DownloadFolder(FileSystem fileSystem, Path folder) {
    this.fileSystem = fileSystem;
    this.folder = folder;
  }

  /**
   * Reads every download, and creates the folder when it is missing.
   *
   * @return the downloads, oldest first, or a {@link FileSystemException} naming the file that cannot be read
   */
  Future<List<Download>> load() {
    return fileSystem.mkdirs(folder.toString())
        .compose(_ -> fileSystem.readDir(folder.toString(), ".*\\.pb"))
        .compose(files -> Future.all(files.stream().map(file -> fileSystem.readFile(file).map(this::parse)
            .recover(failure -> Future.failedFuture(new FileSystemException("Download file '" + file
                + "' cannot be read: " + failure.getMessage(), failure))))
            .toList()))
        .map(all -> all.<Download> list().stream()
            .sorted(Comparator.comparing((Download download) -> download.getCreatedAt().getSeconds())
                .thenComparing(download -> download.getCreatedAt().getNanos()))
            .toList());
  }

  /**
   * Writes a download in place of the file it has. A write that fails is logged, and the next write of the download
   * replaces the file again.
   */
  void write(Download download) {
    Path file = folder.resolve(download.getId() + ".pb");
    lastWrite = lastWrite.transform(_ -> new AtomicFile(fileSystem, file).write(Buffer.buffer(download.toByteArray()))
        .onFailure(failure -> LOGGER.log(System.Logger.Level.WARNING, () -> "Download file '" + file
            + "' cannot be written: " + failure.getMessage())));
  }

  void delete(String id) {
    Path file = folder.resolve(id + ".pb");
    lastWrite = lastWrite.transform(_ -> fileSystem.delete(file.toString()).onFailure(failure -> LOGGER.log(
        System.Logger.Level.WARNING, () -> "Download file '" + file + "' cannot be deleted: " + failure
            .getMessage())));
  }

  /**
   * @return done once every write and delete asked for so far has completed, whether it succeeded or failed
   */
  Future<Void> close() {
    return lastWrite.transform(_ -> Future.succeededFuture());
  }

  private Download parse(Buffer content) {
    try {
      return Download.parseFrom(content.getBytes());
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException(e.getMessage(), e);
    }
  }
}
