package dev.cloudeko.artifacts.download.impl;

import com.google.protobuf.Timestamp;
import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import dev.cloudeko.artifacts.download.internal.DownloadQueue;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import dev.cloudeko.artifacts.store.internal.ReferenceName;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.grpc.common.GrpcStatus;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The {@link DownloadQueue} over a {@link DownloadStore}, with 3 {@link DownloadWorker}s that each run the oldest queued
 * download. The {@link Source} of each download that has not finished is kept in memory, with its login, until the
 * download ends.
 */
public final class DownloadQueueImpl implements DownloadQueue {

  private static final int WORKER_COUNT = 3;

  private final Vertx vertx;
  private final ArtifactStore store;
  private final DownloadProxy proxy;
  private final DownloadStore downloads;
  private final Path tmp;
  private final Map<String, Source> sourceById = new HashMap<>();
  private final List<DownloadWorker> workers;
  private boolean closed;

  public DownloadQueueImpl(Vertx vertx, ArtifactStore store, Path folder, Map<String, String> environment) {
    this.vertx = vertx;
    this.store = store;
    this.proxy = new DownloadProxy(environment);
    this.downloads = new DownloadStore(vertx, folder.resolve("downloads"));
    this.tmp = folder.resolve("tmp");
    this.workers = Stream.generate(() -> new DownloadWorker(vertx, downloads, store, tmp)).limit(WORKER_COUNT).toList();
  }

  @Override
  public Future<Void> load() {
    return downloads.load().compose(loaded -> {
      loaded.stream().filter(download -> !FINISHED_STATES.contains(download.getState())).forEach(download -> {
        if (download.getHasLogin()) {
          downloads.transition(download.getId(), DownloadTransition.FAIL, failed -> failed.setError("The service restarted, "
              + "and it never stores the login of a download. Start the download again."));
        } else {
          sourceById.put(download.getId(), Source.create(download, vertx, proxy));
          downloads.transition(download.getId(), DownloadTransition.REQUEUE);
        }
      });
      return vertx.fileSystem().mkdirs(tmp.toString())
          .compose(_ -> vertx.fileSystem().readDir(tmp.toString()));
    }).compose(folders -> Future.all(folders.stream()
        .map(Path::of)
        .filter(folder -> !sourceById.containsKey(folder.getFileName().toString()))
        .map(folder -> vertx.executeBlocking(() -> {
          new FileTree(folder).delete();
          return null;
        }, false))
        .toList()))
        .<Void> mapEmpty()
        .onSuccess(_ -> startQueued());
  }

  @Override
  public Future<Download> start(StartDownloadRequest request) {
    Source source;
    Download download;
    try {
      List<String> references = request.getReferencesList().stream().map(name -> new ReferenceName(name).text())
          .toList();
      source = Source.create(request, vertx, proxy);
      Instant now = Instant.now();
      Timestamp timestamp = Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()).build();
      download = source.copyTo(Download.newBuilder().setId(UUID.randomUUID().toString())
          .setState(DownloadState.DOWNLOAD_STATE_QUEUED).addAllReferences(references).setCreatedAt(timestamp)
          .setUpdatedAt(timestamp)).build();
    } catch (IllegalArgumentException e) {
      return Future.failedFuture(e);
    }
    String checksum = download.getChecksum();
    if (download.hasChecksum() && store.has(new Digest(checksum))) {
      return Future.all(download.getReferencesList().stream()
          .map(name -> store.setReference(new ReferenceName(name), new Digest(checksum)))
          .toList())
          .map(_ -> {
            Download succeeded = download.toBuilder().setState(DownloadState.DOWNLOAD_STATE_SUCCEEDED)
                .setDigest(checksum).build();
            downloads.add(succeeded);
            return succeeded;
          });
    }
    Optional<Download> unfinished = download.hasChecksum() ? downloads.findUnfinished(checksum) : Optional.empty();
    if (unfinished.isPresent()) {
      return Future.succeededFuture(downloads.addReferences(unfinished.get().getId(), download
          .getReferencesList()));
    }
    sourceById.put(download.getId(), source);
    downloads.add(download);
    startQueued();
    return Future.succeededFuture(download);
  }

  @Override
  public Future<Download> get(String id) {
    return downloads.get(id);
  }

  @Override
  public List<Download> list() {
    return downloads.list();
  }

  @Override
  public int count(DownloadState state) {
    return downloads.count(state);
  }

  @Override
  public void watch(Handler<Download> watcher) {
    downloads.watch(watcher);
  }

  @Override
  public void unwatch(Handler<Download> watcher) {
    downloads.unwatch(watcher);
  }

  @Override
  public Future<Download> cancel(String id) {
    return downloads.get(id).compose(download -> {
      if (FINISHED_STATES.contains(download.getState())) {
        return Future.failedFuture(new StatusException(GrpcStatus.FAILED_PRECONDITION, "Download '" + id
            + "' has finished."));
      }
      Download cancelled = downloads.transition(id, DownloadTransition.CANCEL);
      sourceById.remove(id);
      return Future.all(workers.stream().filter(worker -> worker.isRunning(id)).map(DownloadWorker::stop).toList())
          .compose(_ -> vertx.executeBlocking(() -> {
            new FileTree(tmp.resolve(id)).delete();
            return null;
          }, false))
          .map(cancelled);
    });
  }

  @Override
  public Future<Void> close() {
    closed = true;
    return Future.all(workers.stream().map(DownloadWorker::stop).toList())
        .compose(_ -> downloads.close());
  }

  /**
   * Gives each idle worker the oldest queued download.
   */
  private void startQueued() {
    Iterator<Download> queued = downloads.list().stream()
        .filter(download -> download.getState() == DownloadState.DOWNLOAD_STATE_QUEUED).iterator();
    for (DownloadWorker worker : workers) {
      if (closed || !queued.hasNext()) {
        return;
      }
      if (worker.isIdle()) {
        String id = queued.next().getId();
        worker.run(id, sourceById.get(id)).onComplete(_ -> {
          sourceById.remove(id);
          startQueued();
        });
      }
    }
  }
}
