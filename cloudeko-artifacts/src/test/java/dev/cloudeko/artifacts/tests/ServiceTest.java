package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.ArtifactServer;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.HttpSource;
import dev.cloudeko.artifacts.api.v1.PathSource;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import dev.cloudeko.artifacts.api.v1.WatchDownloadsRequest;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.net.SocketAddress;
import io.vertx.grpc.client.GrpcClient;
import io.vertx.grpc.common.GrpcStatus;
import io.vertx.grpc.common.ServiceMethod;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

abstract class ServiceTest extends VertxTest {

  protected static final String HELLO = "sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";
  protected static final String OTHER = "sha256:" + "1".repeat(64);

  @TempDir
  protected Path folder;

  protected Path dataDirectory;
  protected Path socket;
  protected Map<String, String> environment = Map.of();

  private String deploymentId;
  protected GrpcClient client;
  private Context context;

  record Answer<T>(GrpcStatus status, String message, List<T> messages) {
  }

  @BeforeEach
  void createClient() throws IOException {
    folder = folder.toRealPath();
    dataDirectory = folder.resolve("artifacts");
    socket = folder.resolve("artifacts.sock");
    client = GrpcClient.client(vertx);
    context = vertx.getOrCreateContext();
  }

  protected void start() throws TimeoutException {
    deploymentId = vertx.deployVerticle(ArtifactServer.create(dataDirectory, socket, environment)).await(TIMEOUT);
  }

  protected void stop() throws TimeoutException {
    vertx.undeploy(deploymentId).await(TIMEOUT);
  }

  protected void restart() throws TimeoutException {
    stop();
    start();
  }

  protected <Req, Resp> Answer<Resp> call(ServiceMethod<Resp, Req> method, Req request) throws TimeoutException {
    return onContext(() -> client.request(SocketAddress.domainSocketAddress(socket.toString()), method)
        .compose(call -> call.send(request))
        .<Answer<Resp>> compose(response -> {
          Promise<Answer<Resp>> answer = Promise.promise();
          List<Resp> messages = new ArrayList<>();
          response.handler(messages::add);
          response.endHandler(_ -> answer.tryComplete(new Answer<>(response.status(), response.statusMessage(),
              messages)));
          response.exceptionHandler(_ -> answer.tryComplete(new Answer<>(response.status(), response
              .statusMessage(), messages)));
          return answer.future();
        }))
        .await(TIMEOUT);
  }

  private <T> Future<T> onContext(Supplier<Future<T>> call) {
    Promise<T> result = Promise.promise();
    context.runOnContext(_ -> call.get().onComplete(result));
    return result.future();
  }

  protected <Req, Resp> Resp callForMessage(ServiceMethod<Resp, Req> method, Req request) throws TimeoutException {
    Answer<Resp> answer = call(method, request);
    assertThat(answer.status()).as(answer.message()).isEqualTo(GrpcStatus.OK);
    return answer.messages().getFirst();
  }

  protected Future<Download> watch(Predicate<Download> condition, String... ids) {
    Promise<Download> found = Promise.promise();
    context.runOnContext(_ -> client.request(SocketAddress.domainSocketAddress(socket.toString()),
        ArtifactServiceGrpcClient.WatchDownloads)
        .compose(call -> call.send(WatchDownloadsRequest.newBuilder().addAllIds(List.of(ids)).build())
            .onSuccess(response -> response.handler(download -> {
              if (condition.test(download) && found.tryComplete(download)) {
                call.cancel();
              }
            })))
        .onFailure(found::tryFail));
    return found.future();
  }

  protected Download startDownload(StartDownloadRequest request) throws TimeoutException {
    return callForMessage(ArtifactServiceGrpcClient.StartDownload, request);
  }

  protected Download awaitFinished(String id) throws TimeoutException {
    return call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder().addIds(id).build())
        .messages().getLast();
  }

  protected Download download(StartDownloadRequest request) throws TimeoutException {
    return awaitFinished(startDownload(request).getId());
  }

  protected StartDownloadRequest pathRequest(Path path, String... references) {
    return StartDownloadRequest.newBuilder().setPath(PathSource.newBuilder().setPath(path.toString()))
        .addAllReferences(List.of(references)).build();
  }

  protected StartDownloadRequest.Builder httpRequest(String checksum, String... urls) {
    return StartDownloadRequest.newBuilder().setHttp(HttpSource.newBuilder().setChecksum(checksum).addAllUrls(List.of(
        urls)));
  }

  protected Path getFolder(String digest) {
    return dataDirectory.resolve("sha256").resolve(digest.substring("sha256:".length())).resolve("files");
  }

  protected void assertStatus(Answer<?> answer, GrpcStatus status, String message) {
    assertThat(answer.status()).isEqualTo(status);
    assertThat(answer.message()).isEqualTo(message);
  }
}
