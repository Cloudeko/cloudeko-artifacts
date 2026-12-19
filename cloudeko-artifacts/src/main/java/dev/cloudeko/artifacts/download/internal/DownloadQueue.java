package dev.cloudeko.artifacts.download.internal;

import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import dev.cloudeko.artifacts.download.impl.DownloadQueueImpl;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.file.FileSystemException;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The downloads of the service, which bring files into an {@link ArtifactStore}. A download is started, runs, may wait
 * to retry, and ends once it has succeeded, failed or been cancelled. At most 3 run at a time, in the order they were
 * started, and a download that waits to retry keeps its place.
 *
 * <h2><a id="records">Records</a></h2>
 *
 * <p>
 * Each download is a {@link Download} message, kept in memory and in {@code downloads/<id>.pb} of the data folder. A
 * download that finished more than 24 hours ago is deleted. What a download receives is kept in its work folder,
 * {@code tmp/<id>/} of the data folder, until it ends. The login of a download is kept in memory only, until
 * the download ends: it is never written, logged or returned.
 *
 * <h2><a id="restart">Restart</a></h2>
 *
 * <p>
 * When the queue loads, a download that had not finished is queued again, and goes on from what its work folder
 * has. One whose source has a login fails, as its login was never written. A work folder of no download that goes
 * on is deleted.
 *
 * <p>
 * It is used on one Vert.x context only, and calls its watchers on that context.
 */
public interface DownloadQueue {

  /**
   * The states of a download that has ended.
   */
  Set<DownloadState> FINISHED_STATES = Set.of(DownloadState.DOWNLOAD_STATE_SUCCEEDED,
      DownloadState.DOWNLOAD_STATE_FAILED, DownloadState.DOWNLOAD_STATE_CANCELLED);

  /**
   * Creates the queue of a store, with its records in {@code downloads/} and its work folders in {@code tmp/} of the
   * data folder, each created when it is missing.
   *
   * @param vertx the Vert.x instance
   * @param store the store the downloads add their artifacts to
   * @param folder the data folder
   * @param environment the environment of the service, which names the proxies
   * @return the queue, not loaded yet
   * @throws IllegalArgumentException naming the variable when a proxy in the environment is not the URL of an HTTP
   * proxy
   */
  static DownloadQueue create(Vertx vertx, ArtifactStore store, Path folder, Map<String, String> environment) {
    return new DownloadQueueImpl(vertx, store, folder, environment);
  }

  /**
   * Reads the records, queues again the downloads that had not finished, deletes the work folders of no download
   * that goes on, and starts the queue.
   *
   * @return done, or a {@link FileSystemException} naming the file or folder that cannot be read
   */
  Future<Void> load();

  /**
   * Starts a download. When the store has its checksum, the download succeeds at once, with its references set. When
   * a download of the same checksum has not finished, that download gets its references, and is returned in its
   * place. A download without a checksum always runs.
   *
   * @return the download, or an {@link IllegalArgumentException} naming what is wrong when the request is not a
   * download
   */
  Future<Download> start(StartDownloadRequest request);

  /**
   * @return the download, or a {@code NOT_FOUND} {@link StatusException} when it does not exist
   */
  Future<Download> get(String id);

  /**
   * @return every download, oldest first
   */
  List<Download> list();

  /**
   * @return the number of downloads in a state
   */
  int count(DownloadState state);

  /**
   * Calls a watcher with each download that is added or changes, from now on, until it is unwatched.
   */
  void watch(Handler<Download> watcher);

  /**
   * Stops calling a watcher, and does nothing when it does not watch.
   */
  void unwatch(Handler<Download> watcher);

  /**
   * Cancels a download that has not finished, stops it, and deletes its work folder.
   *
   * @return the download, or a {@link StatusException}: {@code NOT_FOUND} when it does not exist,
   * {@code FAILED_PRECONDITION} when it has finished
   */
  Future<Download> cancel(String id);

  /**
   * Stops every download and keeps what it received, so the next load goes on from it.
   *
   * @return done once every record is written
   */
  Future<Void> close();
}
