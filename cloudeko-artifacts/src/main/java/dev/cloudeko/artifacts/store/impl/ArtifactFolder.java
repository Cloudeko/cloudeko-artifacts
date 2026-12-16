package dev.cloudeko.artifacts.store.impl;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Timestamp;
import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactResponse;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.StagedArtifact;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The folder of one artifact, {@code sha256/<hex>/}: its read-only files in {@code files/}, and its record, the
 * {@link Artifact} message, in {@code artifact.pb}. The record has no folder: the artifact gets the absolute path of
 * {@code files/} when it is read. Hashing, moving and deleting run on worker threads.
 *
 * @param vertx the Vert.x instance
 * @param folder the folder
 */
record ArtifactFolder(Vertx vertx, Path folder) {

  private static final String FILES_FOLDER = "files";
  private static final String RECORD_FILE = "artifact.pb";

  /**
   * Runs an operation while it holds the Vert.x local lock named by the absolute path of the folder. An operation
   * waits, without a timeout, until every operation that took the lock before it has completed.
   *
   * @param operation the operation
   * @return the result of the operation
   */
  <T> Future<T> withLock(Supplier<Future<T>> operation) {
    return vertx.sharedData().withLocalLock(folder.toAbsolutePath().toString(), Long.MAX_VALUE, operation);
  }

  /**
   * @return the artifact of the record, or empty when the folder has no record
   */
  Future<Optional<Artifact>> read() {
    String record = folder.resolve(RECORD_FILE).toString();
    return vertx.fileSystem().exists(record).compose(exists -> exists
        ? vertx.fileSystem().readFile(record).map(content -> Optional.of(parse(content)))
        : Future.succeededFuture(Optional.empty()));
  }

  /**
   * Makes the files of a staged artifact read-only, writes the record beside them, and moves the staged folder in
   * place of this one in one move.
   *
   * @param staged the staged artifact
   * @param createdAt the time the artifact enters the store
   * @return the artifact, or a failure when the files cannot be read or moved
   */
  Future<Artifact> moveIn(StagedArtifact staged, Instant createdAt) {
    return vertx.executeBlocking(() -> {
      FileTree files = new FileTree(staged.folder().resolve(FILES_FOLDER));
      files.makeReadOnly();
      byte[] record = Artifact.newBuilder()
          .setDigest(staged.digest().text())
          .setSizeBytes(files.computeSize())
          .setContentDigest(files.computeDigest().text())
          .setSource(staged.source())
          .setCreatedAt(Timestamp.newBuilder().setSeconds(createdAt.getEpochSecond()).setNanos(createdAt.getNano()))
          .build()
          .toByteArray();
      Files.write(staged.folder().resolve(RECORD_FILE), record);
      new FileTree(folder).delete();
      Files.move(staged.folder(), folder, StandardCopyOption.ATOMIC_MOVE);
      return parse(Buffer.buffer(record));
    }, false);
  }

  /**
   * Hashes the files again and compares them with the content digest of the record. A file that is missing makes the
   * artifact not intact.
   *
   * @param artifact the artifact of the folder
   * @return the response, or a failure when a file cannot be read
   */
  Future<VerifyArtifactResponse> verify(Artifact artifact) {
    return vertx.executeBlocking(() -> {
      try {
        String contentDigest = new FileTree(folder.resolve(FILES_FOLDER)).computeDigest().text();
        return VerifyArtifactResponse.newBuilder().setIntact(contentDigest.equals(artifact.getContentDigest()))
            .setContentDigest(contentDigest).build();
      } catch (NoSuchFileException e) {
        return VerifyArtifactResponse.newBuilder().setIntact(false).build();
      }
    }, false);
  }

  /**
   * Deletes the folder, and does nothing when it does not exist.
   *
   * @return done, or a failure when a file cannot be deleted
   */
  Future<Void> delete() {
    return vertx.executeBlocking(() -> {
      new FileTree(folder).delete();
      return null;
    }, false);
  }

  private Artifact parse(Buffer record) {
    try {
      return Artifact.parseFrom(record.getBytes()).toBuilder().setFolder(folder.resolve(FILES_FOLDER).toAbsolutePath()
          .toString()).build();
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException("Record '" + folder.resolve(RECORD_FILE) + "' cannot be read: " + e.getMessage(), e);
    }
  }
}
