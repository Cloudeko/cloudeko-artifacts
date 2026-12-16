package dev.cloudeko.artifacts.download.impl;

import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import dev.cloudeko.artifacts.store.internal.ReferenceName;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;

/**
 * One of the 3 workers of a {@link DownloadQueueImpl}, which runs one download at a time: it moves the download to
 * {@code RUNNING}, its {@link Source} fetches and stages the files in the work folder of the download, the
 * {@link ArtifactStore} takes them with the references the download has then, and the download moves to
 * {@code SUCCEEDED} or {@code FAILED}.
 *
 * <p>
 * A finished download has its work folder deleted. A stopped worker leaves the work folder and the state of its
 * download, for a cancel to end or a restart to go on from. It is used on the Vert.x context of its queue only.
 */
final class DownloadWorker {

  private final Vertx vertx;
  private final DownloadStore downloads;
  private final ArtifactStore store;
  private final Path tmp;
  private String downloadId;
  private Source source;
  private Future<Void> currentRun = Future.succeededFuture();
  private boolean stopped;

  DownloadWorker(Vertx vertx, DownloadStore downloads, ArtifactStore store, Path tmp) {
    this.vertx = vertx;
    this.downloads = downloads;
    this.store = store;
    this.tmp = tmp;
  }

  /**
   * @return whether this worker is running no download
   */
  boolean isIdle() {
    return downloadId == null;
  }

  /**
   * @param downloadId the id of a download
   * @return whether this worker is running the download
   */
  boolean isRunning(String downloadId) {
    return downloadId.equals(this.downloadId);
  }

  /**
   * Runs a queued download until it succeeds, fails or the worker is stopped.
   *
   * @param id the download, {@code QUEUED}
   * @param source the source of the download
   * @return done once the worker is idle again, never failed
   */
  Future<Void> run(String id, Source source) {
    downloadId = id;
    this.source = source;
    stopped = false;
    Path workFolder = tmp.resolve(id);
    downloads.transition(id, DownloadTransition.RUN);
    currentRun = Future.<Void> succeededFuture().compose(_ -> source.fetch(workFolder, downloads, id))
        .compose(staged -> stopped
            ? Future.failedFuture(new CancellationException())
            : store.add(staged, () -> downloads.getReferences(id).stream().map(ReferenceName::new)
                .toList()))
        .eventually(() -> stopped
            ? Future.succeededFuture()
            : vertx.executeBlocking(() -> {
              new FileTree(workFolder).delete();
              return null;
            }, false))
        .andThen(added -> {
          if (stopped) {
            return;
          }
          if (added.succeeded()) {
            downloads.transition(id, DownloadTransition.SUCCEED, download -> download.setDigest(added.result().getDigest())
                .clearError());
          } else {
            downloads.transition(id, DownloadTransition.FAIL, download -> download.setError(added.cause().getMessage()));
          }
        })
        .<Void> mapEmpty()
        .otherwiseEmpty()
        .andThen(_ -> {
          downloadId = null;
          this.source = null;
        });
    return currentRun;
  }

  /**
   * Stops the download it runs, and keeps what it received.
   *
   * @return done once the worker is idle
   */
  Future<Void> stop() {
    if (source != null) {
      stopped = true;
      source.stop();
    }
    return currentRun;
  }
}
