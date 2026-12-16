package dev.cloudeko.artifacts.impl;

import dev.cloudeko.artifacts.ArtifactServer;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcService;
import dev.cloudeko.artifacts.download.internal.DownloadQueue;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.file.FileSystem;
import io.vertx.core.file.FileSystemException;
import io.vertx.core.net.SocketAddress;
import io.vertx.grpc.server.GrpcServer;
import java.net.SocketException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * The {@link ArtifactServer} over an {@link ArtifactStore} in the data folder, a {@link DownloadQueue} with its records
 * in {@code downloads/} and its work folders in {@code tmp/}, and a Vert.x gRPC server on a Unix domain socket, all
 * on the context it is deployed on.
 */
public final class ArtifactServerImpl implements ArtifactServer {

  private static final System.Logger LOGGER = System.getLogger(ArtifactServerImpl.class.getName());

  private final Path dataDirectory;
  private final Path socket;
  private final Map<String, String> environment;
  private DownloadQueue queue;

  public ArtifactServerImpl(Path dataDirectory, Path socket, Map<String, String> environment) {
    this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    this.socket = Objects.requireNonNull(socket, "socket");
    this.environment = Map.copyOf(environment);
  }

  @Override
  public Future<?> deploy(Context context) {
    Vertx vertx = context.owner();
    ArtifactStore store = ArtifactStore.create(vertx, dataDirectory);
    try {
      queue = DownloadQueue.create(vertx, store, dataDirectory, environment);
    } catch (IllegalArgumentException e) {
      return Future.failedFuture(e);
    }
    FileSystem fileSystem = vertx.fileSystem();
    return fileSystem.mkdirs(dataDirectory.toString())
        .recover(failure -> Future.failedFuture(new FileSystemException("Data folder '" + dataDirectory
            + "' cannot be created: " + failure.getMessage(), failure)))
        .compose(_ -> store.load())
        .compose(_ -> queue.load())
        .compose(_ -> fileSystem.exists(socket.toString())
            .compose(exists -> exists ? fileSystem.delete(socket.toString()) : Future.succeededFuture())
            .compose(_ -> vertx.createHttpServer()
                .requestHandler(GrpcServer.server(vertx).addService(ArtifactServiceGrpcService.of(
                    new ArtifactServiceImpl(vertx, dataDirectory, store, queue))))
                .listen(SocketAddress.domainSocketAddress(socket.toString())))
            .recover(failure -> Future.failedFuture(new SocketException("Socket '" + socket + "' cannot be opened: "
                + failure.getMessage(), failure))))
        .onSuccess(_ -> LOGGER.log(System.Logger.Level.INFO, () -> "The artifact service listens on '" + socket
            + "'."));
  }

  @Override
  public Future<?> undeploy(Context context) {
    return queue == null ? Future.succeededFuture() : queue.close();
  }
}
