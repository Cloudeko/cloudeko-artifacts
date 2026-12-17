package dev.cloudeko.artifacts.impl;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceService;
import dev.cloudeko.artifacts.api.v1.CancelDownloadRequest;
import dev.cloudeko.artifacts.api.v1.DeleteReferenceRequest;
import dev.cloudeko.artifacts.api.v1.DeleteReferenceResponse;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
import dev.cloudeko.artifacts.api.v1.GetDownloadRequest;
import dev.cloudeko.artifacts.api.v1.GetStatusRequest;
import dev.cloudeko.artifacts.api.v1.GetStatusResponse;
import dev.cloudeko.artifacts.api.v1.ListArtifactsRequest;
import dev.cloudeko.artifacts.api.v1.ListArtifactsResponse;
import dev.cloudeko.artifacts.api.v1.ListDownloadsRequest;
import dev.cloudeko.artifacts.api.v1.ListDownloadsResponse;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.ListReferencesResponse;
import dev.cloudeko.artifacts.api.v1.PruneRequest;
import dev.cloudeko.artifacts.api.v1.PruneResponse;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.SetReferenceRequest;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactRequest;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactResponse;
import dev.cloudeko.artifacts.api.v1.WatchDownloadsRequest;
import dev.cloudeko.artifacts.download.internal.DownloadQueue;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import dev.cloudeko.artifacts.store.internal.ReferenceName;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.streams.WriteStream;
import io.vertx.grpc.common.GrpcStatus;
import io.vertx.grpc.server.GrpcServerResponse;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;

/**
 * The calls of {@code cloudeko.artifacts.v1.ArtifactService} over an {@link ArtifactStore} and a
 * {@link DownloadQueue}. A failure becomes a gRPC status with its message: {@code INVALID_ARGUMENT} for an
 * {@link IllegalArgumentException}, the status of a {@link StatusException}, and {@code INTERNAL} for any other
 * failure, such as a file of the data folder that cannot be written.
 */
final class ArtifactServiceImpl extends ArtifactServiceService {

  private final Vertx vertx;
  private final Path dataDirectory;
  private final ArtifactStore store;
  private final DownloadQueue queue;

  ArtifactServiceImpl(Vertx vertx, Path dataDirectory, ArtifactStore store, DownloadQueue queue) {
    this.vertx = vertx;
    this.dataDirectory = dataDirectory;
    this.store = store;
    this.queue = queue;
  }

  @Override
  public Future<GetStatusResponse> getStatus(GetStatusRequest request) {
    return vertx.fileSystem().fsProps(dataDirectory.toString())
        .map(props -> GetStatusResponse.newBuilder()
            .setVersion(Version.VERSION)
            .setArtifactCount(store.list().size())
            .setArtifactBytes(store.countBytes())
            .setFreeBytes(props.usableSpace())
            .setQueuedDownloads(queue.count(DownloadState.DOWNLOAD_STATE_QUEUED) + queue.count(
                DownloadState.DOWNLOAD_STATE_WAITING))
            .setRunningDownloads(queue.count(DownloadState.DOWNLOAD_STATE_RUNNING))
            .build())
        .recover(this::fail);
  }

  @Override
  public Future<Download> startDownload(StartDownloadRequest request) {
    return queue.start(request).recover(this::fail);
  }

  @Override
  public Future<Download> getDownload(GetDownloadRequest request) {
    return queue.get(request.getId()).recover(this::fail);
  }

  @Override
  public Future<ListDownloadsResponse> listDownloads(ListDownloadsRequest request) {
    return Future.succeededFuture(ListDownloadsResponse.newBuilder().addAllDownloads(queue.list()).build());
  }

  @Override
  protected void watchDownloads(WatchDownloadsRequest request, WriteStream<Download> response) {
    GrpcServerResponse<?, Download> call = (GrpcServerResponse<?, Download>) response;
    (request.getIdsCount() == 0
        ? Future.succeededFuture(queue.list())
        : Future.all(request.getIdsList().stream().distinct().map(queue::get).toList()).map(all -> all
            .<Download> list()))
        .onComplete(current -> new DownloadWatch(call, request.getIdsList()).start(queue, current),
            failure -> fail(failure).onFailure(call::fail));
  }

  @Override
  public Future<Download> cancelDownload(CancelDownloadRequest request) {
    return queue.cancel(request.getId()).recover(this::fail);
  }

  @Override
  public Future<Artifact> getArtifact(GetArtifactRequest request) {
    return Future.succeededFuture(request.getDigest()).map(Digest::new).compose(store::get).recover(this::fail);
  }

  @Override
  public Future<ListArtifactsResponse> listArtifacts(ListArtifactsRequest request) {
    return Future.succeededFuture(ListArtifactsResponse.newBuilder().addAllArtifacts(store.list()).build());
  }

  @Override
  public Future<VerifyArtifactResponse> verifyArtifact(VerifyArtifactRequest request) {
    return Future.succeededFuture(request.getDigest()).map(Digest::new).compose(store::verify).recover(this::fail);
  }

  @Override
  public Future<Reference> setReference(SetReferenceRequest request) {
    return Future.succeededFuture(request).map(_ -> new ReferenceName(request.getName()))
        .compose(name -> store.setReference(name, new Digest(request.getDigest())))
        .recover(this::fail);
  }

  @Override
  public Future<ListReferencesResponse> listReferences(ListReferencesRequest request) {
    return Future.succeededFuture(ListReferencesResponse.newBuilder()
        .addAllReferences(store.listReferences(request.getPrefix())).build());
  }

  @Override
  public Future<DeleteReferenceResponse> deleteReference(DeleteReferenceRequest request) {
    return Future.succeededFuture(request.getName()).map(ReferenceName::new).compose(store::deleteReference)
        .map(DeleteReferenceResponse.getDefaultInstance())
        .recover(this::fail);
  }

  @Override
  public Future<PruneResponse> prune(PruneRequest request) {
    return store.prune().recover(this::fail);
  }

  private <T> Future<T> fail(Throwable failure) {
    return Future.failedFuture(switch (failure) {
      case StatusException status -> status;
      case IllegalArgumentException _ -> new StatusException(GrpcStatus.INVALID_ARGUMENT, failure.getMessage());
      default -> new StatusException(GrpcStatus.INTERNAL, failure.getMessage());
    });
  }
}
