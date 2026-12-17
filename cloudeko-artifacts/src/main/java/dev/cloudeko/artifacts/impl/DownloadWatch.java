package dev.cloudeko.artifacts.impl;

import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.download.internal.DownloadQueue;
import io.vertx.core.Handler;
import io.vertx.grpc.server.GrpcServerResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A call of {@code WatchDownloads}: it sends each download it names as it is now, then each change of one. It ends
 * once every download it names has finished. Without IDs, it sends every download and never ends. It stops watching
 * once its call fails, such as when its caller cancels.
 */
final class DownloadWatch implements Handler<Download> {

  private final GrpcServerResponse<?, Download> call;
  private final Set<String> watchedIds;
  private final Set<String> unfinishedIds = new HashSet<>();
  private DownloadQueue queue;

  DownloadWatch(GrpcServerResponse<?, Download> call, List<String> watchedIds) {
    this.call = call;
    this.watchedIds = Set.copyOf(watchedIds);
  }

  /**
   * Sends the downloads as they are now, and watches the queue for their changes.
   *
   * @param current the downloads it names, or every download when it names none
   */
  void start(DownloadQueue queue, List<Download> current) {
    if (call.isCancelled()) {
      return;
    }
    call.writeHead();
    current.forEach(this::handle);
    if (!watchedIds.isEmpty() && unfinishedIds.isEmpty()) {
      call.end();
      return;
    }
    this.queue = queue;
    queue.watch(this);
    call.exceptionHandler(_ -> queue.unwatch(this));
  }

  @Override
  public void handle(Download download) {
    if (call.isCancelled() && queue != null) {
      queue.unwatch(this);
    }
    if (call.isCancelled() || !watchedIds.isEmpty() && !watchedIds.contains(download.getId())) {
      return;
    }
    call.write(download);
    if (DownloadQueue.FINISHED_STATES.contains(download.getState())) {
      unfinishedIds.remove(download.getId());
    } else {
      unfinishedIds.add(download.getId());
    }
    if (!watchedIds.isEmpty() && unfinishedIds.isEmpty() && queue != null) {
      queue.unwatch(this);
      call.end();
    }
  }
}
