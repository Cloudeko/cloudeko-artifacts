package dev.cloudeko.artifacts.download.impl;

import com.google.protobuf.Timestamp;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.download.internal.DownloadQueue;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.file.FileSystemException;
import io.vertx.grpc.common.GrpcStatus;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;

/**
 * Every download the service knows, oldest first, in memory and in a {@link DownloadFolder}, and the only one that
 * changes a download. Its state changes only by a {@link DownloadTransition}.
 *
 * <p>
 * A change is written when it changes the state, the transfers or the references of a download, before the watchers
 * hear of it. The bytes received change often, and are not written. A download that finished more than 24 hours ago
 * is deleted, when the downloads load and every hour. It is used on one Vert.x context only.
 */
final class DownloadStore {

  private static final Duration RETENTION = Duration.ofHours(24);
  private static final Duration EXPIRY_CHECK_PERIOD = Duration.ofHours(1);

  private final Vertx vertx;
  private final DownloadFolder folder;
  private final Map<String, Download> downloadById = new LinkedHashMap<>();
  private final List<Handler<Download>> watchers = new ArrayList<>();
  private long expiryTimer = -1;

  DownloadStore(Vertx vertx, Path folder) {
    this.vertx = vertx;
    this.folder = new DownloadFolder(vertx.fileSystem(), folder);
  }

  /**
   * Reads the downloads, and deletes those that finished more than 24 hours ago.
   *
   * @return the downloads, or a {@link FileSystemException} naming the file of a download that cannot be read
   */
  Future<List<Download>> load() {
    return folder.load().map(downloads -> {
      downloads.forEach(download -> downloadById.put(download.getId(), download));
      deleteExpired();
      expiryTimer = vertx.setPeriodic(EXPIRY_CHECK_PERIOD.toMillis(), _ -> deleteExpired());
      return list();
    });
  }

  /**
   * @param id the id of a download that exists
   * @return the names of the references the download sets
   */
  List<String> getReferences(String id) {
    return downloadById.get(id).getReferencesList();
  }

  /**
   * @return the download, or a {@code NOT_FOUND} {@link StatusException} when it does not exist
   */
  Future<Download> get(String id) {
    Download download = downloadById.get(id);
    return download == null
        ? Future.failedFuture(new StatusException(GrpcStatus.NOT_FOUND, "Download '" + id + "' does not exist."))
        : Future.succeededFuture(download);
  }

  /**
   * @return the download of a checksum that has not finished
   */
  Optional<Download> findUnfinished(String checksum) {
    return downloadById.values().stream()
        .filter(download -> download.getChecksum().equals(checksum)
            && !DownloadQueue.FINISHED_STATES.contains(download.getState()))
        .findFirst();
  }

  List<Download> list() {
    return List.copyOf(downloadById.values());
  }

  int count(DownloadState state) {
    return (int) downloadById.values().stream().filter(download -> download.getState() == state).count();
  }

  void watch(Handler<Download> watcher) {
    watchers.add(watcher);
  }

  void unwatch(Handler<Download> watcher) {
    watchers.remove(watcher);
  }

  /**
   * Adds a new download, {@code QUEUED}, or {@code SUCCEEDED} when the store has its artifact already.
   */
  void add(Download download) {
    downloadById.put(download.getId(), download);
    folder.write(download);
    List.copyOf(watchers).forEach(watcher -> watcher.handle(download));
  }

  /**
   * Adds the references a download does not have yet.
   *
   * @return the download as it is now
   */
  Download addReferences(String id, List<String> references) {
    return update(id, download -> {
      references.stream().filter(name -> !download.getReferencesList().contains(name))
          .forEach(download::addReferences);
      return download;
    });
  }

  /**
   * Moves a download to another state.
   *
   * @return the download as it is now
   * @throws IllegalStateException when the download is not in a state the transition moves from
   */
  Download transition(String id, DownloadTransition transition) {
    return update(id, transition);
  }

  /**
   * Moves a download to another state, and changes it with the state.
   *
   * @param change what else changes with the state
   * @return the download as it is now
   * @throws IllegalStateException when the download is not in a state the transition moves from
   */
  Download transition(String id, DownloadTransition transition, Function<Download.Builder, Download.Builder> change) {
    return update(id, transition.andThen(change));
  }

  /**
   * Counts an attempt to transfer the file from a URL, which goes on from the bytes the file has.
   */
  void addAttempt(String id, String url, long receivedBytes) {
    update(id, download -> download.setAttempts(download.getAttempts() + 1).setUrl(url).setReceivedBytes(receivedBytes));
  }

  void setProgress(String id, long receivedBytes, OptionalLong totalBytes) {
    update(id, download -> {
      totalBytes.ifPresent(download::setTotalBytes);
      return download.setReceivedBytes(receivedBytes);
    });
  }

  void setError(String id, String error) {
    update(id, download -> download.setError(error));
  }

  /**
   * Stops deleting expired downloads.
   *
   * @return done once every change is written
   */
  Future<Void> close() {
    vertx.cancelTimer(expiryTimer);
    return folder.close();
  }

  /**
   * Changes a download, and stamps it with the time of the change.
   */
  private Download update(String id, Function<Download.Builder, Download.Builder> change) {
    Download previous = downloadById.get(id);
    Instant now = Instant.now();
    Download next = change.apply(previous.toBuilder())
        .setUpdatedAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()))
        .build();
    downloadById.put(id, next);
    if (previous.getState() != next.getState() || previous.getAttempts() != next.getAttempts() || !previous
        .getReferencesList().equals(next.getReferencesList())) {
      folder.write(next);
    }
    List.copyOf(watchers).forEach(watcher -> watcher.handle(next));
    return next;
  }

  private void deleteExpired() {
    long expiredBefore = Instant.now().minus(RETENTION).getEpochSecond();
    downloadById.values().stream()
        .filter(download -> DownloadQueue.FINISHED_STATES.contains(download.getState())
            && download.getUpdatedAt().getSeconds() < expiredBefore)
        .map(Download::getId)
        .toList()
        .forEach(id -> {
          downloadById.remove(id);
          folder.delete(id);
        });
  }
}
