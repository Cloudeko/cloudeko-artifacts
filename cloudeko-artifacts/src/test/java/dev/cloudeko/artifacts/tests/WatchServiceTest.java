package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.CancelDownloadRequest;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.WatchDownloadsRequest;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;
import io.vertx.grpc.client.GrpcClientRequest;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WatchServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";

  private TestHttpServer server;
  private final Promise<HttpServerRequest> held = Promise.promise();

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
    start();
  }

  @Nested
  class Named {

    @Test
    void sendsADownloadAsItIsThenEachChangeUntilItFinishes() throws TimeoutException {
      String id = startHeldDownload();
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build());
      watch.await(download -> download.getState() == DownloadState.DOWNLOAD_STATE_RUNNING);

      server.respond(held.future().await(TIMEOUT));

      assertThat(watch.ended().await(TIMEOUT)).isEqualTo(GrpcStatus.OK);
      assertThat(watch.received()).extracting(Download::getId).containsOnly(id);
      assertThat(watch.received().getFirst().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_RUNNING);
      assertThat(watch.received().getLast().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    }

    @Test
    void endsAtOnceWithADownloadThatHasFinished() throws TimeoutException, IOException {
      String id = download(pathRequest(writeJar("hello"))).getId();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder()
          .addIds(id).build());

      assertThat(answer.status()).isEqualTo(GrpcStatus.OK);
      assertThat(answer.messages()).extracting(Download::getState).containsExactly(
          DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    }

    @Test
    void endsOnceEveryDownloadItNamesHasFinished() throws TimeoutException, IOException {
      String running = startHeldDownload();
      String finished = download(pathRequest(writeJar("other"))).getId();
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(running).addIds(finished).build());
      watch.await(download -> download.getId().equals(running));

      server.respond(held.future().await(TIMEOUT));

      assertThat(watch.ended().await(TIMEOUT)).isEqualTo(GrpcStatus.OK);
      assertThat(watch.received().getLast().getId()).isEqualTo(running);
      assertThat(watch.received().getLast().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    }

    @Test
    void sendsOnlyTheDownloadsItNames() throws TimeoutException, IOException {
      String id = startHeldDownload();
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build());
      watch.await(download -> download.getId().equals(id));

      download(pathRequest(writeJar("other")));
      server.respond(held.future().await(TIMEOUT));

      assertThat(watch.ended().await(TIMEOUT)).isEqualTo(GrpcStatus.OK);
      assertThat(watch.received()).extracting(Download::getId).containsOnly(id);
    }

    @Test
    void sendsTheBytesADownloadReceivesWhileItRuns() throws TimeoutException {
      server.answerNext(JAR, request -> server.sendPart(request, 2));
      String id = startDownload(httpRequest(HELLO, server.url(JAR)).build()).getId();

      Download receiving = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build()).await(
          download -> download.getReceivedBytes() == 2);

      assertThat(receiving.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_RUNNING);
      assertThat(receiving.getTotalBytes()).isEqualTo(5);
    }

    @Test
    void endsWithADownloadThatFailed() throws TimeoutException {
      String id = startHeldDownload(OTHER);
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build());
      watch.await(download -> download.getId().equals(id));

      server.respond(held.future().await(TIMEOUT));

      assertThat(watch.ended().await(TIMEOUT)).isEqualTo(GrpcStatus.OK);
      assertThat(watch.received().getLast().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
      assertThat(watch.received().getLast().getError()).isNotEmpty();
    }

    @Test
    void endsWithADownloadThatWasCancelled() throws TimeoutException {
      String id = startHeldDownload();
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build());
      watch.await(download -> download.getId().equals(id));

      callForMessage(ArtifactServiceGrpcClient.CancelDownload, CancelDownloadRequest.newBuilder().setId(id).build());

      assertThat(watch.ended().await(TIMEOUT)).isEqualTo(GrpcStatus.OK);
      assertThat(watch.received().getLast().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_CANCELLED);
    }

    @Test
    void sendsADownloadItNamesTwiceOnce() throws TimeoutException, IOException {
      String id = download(pathRequest(writeJar("hello"))).getId();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder()
          .addIds(id).addIds(id).build());

      assertThat(answer.status()).isEqualTo(GrpcStatus.OK);
      assertThat(answer.messages()).hasSize(1);
    }
  }

  @Nested
  class Every {

    @Test
    void sendsEveryDownloadAsItIsThenEachChange() throws TimeoutException, IOException {
      String finished = download(pathRequest(writeJar("other"))).getId();
      String running = startHeldDownload();
      Watch watch = new Watch(WatchDownloadsRequest.getDefaultInstance());
      watch.await(download -> download.getId().equals(running));

      server.respond(held.future().await(TIMEOUT));

      watch.await(download -> download.getId().equals(running) && download
          .getState() == DownloadState.DOWNLOAD_STATE_SUCCEEDED);
      assertThat(watch.received()).extracting(Download::getId).contains(finished, running);
    }

    @Test
    void goesOnOnceEveryDownloadHasFinished() throws TimeoutException, IOException {
      download(pathRequest(writeJar("other")));
      Watch watch = new Watch(WatchDownloadsRequest.getDefaultInstance());
      watch.await(download -> download.getState() == DownloadState.DOWNLOAD_STATE_SUCCEEDED);

      String later = download(pathRequest(writeJar("hello"))).getId();

      watch.await(download -> download.getId().equals(later) && download
          .getState() == DownloadState.DOWNLOAD_STATE_SUCCEEDED);
      assertThat(watch.ended().isComplete()).isFalse();
    }

    @Test
    void sendsNothingWhenTheServiceHasNoDownload() throws TimeoutException, IOException {
      Watch watch = new Watch(WatchDownloadsRequest.getDefaultInstance());

      String first = download(pathRequest(writeJar("hello"))).getId();

      watch.await(download -> download.getId().equals(first));
      assertThat(watch.received()).extracting(Download::getId).containsOnly(first);
    }
  }

  @Nested
  class Refused {

    @Test
    void anIdThatNamesNoDownload() throws TimeoutException {
      Answer<Download> answer = call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder()
          .addIds("missing").build());

      assertStatus(answer, GrpcStatus.NOT_FOUND, "Download 'missing' does not exist.");
      assertThat(answer.messages()).isEmpty();
    }

    @Test
    void anIdThatNamesNoDownloadBesideOneThatDoes() throws TimeoutException, IOException {
      String id = download(pathRequest(writeJar("hello"))).getId();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder()
          .addIds(id).addIds("missing").build());

      assertStatus(answer, GrpcStatus.NOT_FOUND, "Download 'missing' does not exist.");
      assertThat(answer.messages()).isEmpty();
    }
  }

  @Nested
  class Cancelled {

    @Test
    void aWatchOfEveryDownloadLeavesTheOthersWatching() throws TimeoutException, IOException {
      Watch cancelled = new Watch(WatchDownloadsRequest.getDefaultInstance());
      Watch other = new Watch(WatchDownloadsRequest.getDefaultInstance());
      String first = download(pathRequest(writeJar("hello"))).getId();
      cancelled.await(download -> download.getId().equals(first));

      cancelled.cancel();
      String second = download(pathRequest(writeJar("other"))).getId();

      other.await(download -> download.getId().equals(second) && download
          .getState() == DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    }

    @Test
    void aWatchOfARunningDownloadLeavesTheDownloadRunning() throws TimeoutException {
      String id = startHeldDownload();
      Watch watch = new Watch(WatchDownloadsRequest.newBuilder().addIds(id).build());
      watch.await(download -> download.getId().equals(id));

      watch.cancel();
      server.respond(held.future().await(TIMEOUT));

      assertThat(awaitFinished(id).getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    }
  }

  private String startHeldDownload() throws TimeoutException {
    return startHeldDownload(HELLO);
  }

  /**
   * Starts an HTTP download whose request the server holds until the test answers it.
   */
  private String startHeldDownload(String checksum) throws TimeoutException {
    server.answerNext(JAR, held::tryComplete);
    String id = startDownload(httpRequest(checksum, server.url(JAR)).build()).getId();
    held.future().await(TIMEOUT);
    return id;
  }

  private Path writeJar(String content) throws IOException {
    return Files.writeString(folder.resolve(content + ".jar"), content);
  }

  /**
   * A call of {@code WatchDownloads} that keeps what it receives.
   */
  private final class Watch {

    private final List<Download> received = new ArrayList<>();
    private final List<Waiter> waiters = new ArrayList<>();
    private final Promise<GrpcStatus> ended = Promise.promise();
    private final GrpcClientRequest<WatchDownloadsRequest, Download> call;

    private record Waiter(Predicate<Download> condition, Promise<Download> found) {
    }

    Watch(WatchDownloadsRequest request) throws TimeoutException {
      call = client.request(SocketAddress.domainSocketAddress(socket.toString()),
          ArtifactServiceGrpcClient.WatchDownloads).await(TIMEOUT);
      call.send(request).onSuccess(response -> {
        response.handler(this::receive);
        response.endHandler(_ -> ended.tryComplete(response.status()));
        response.exceptionHandler(_ -> ended.tryComplete(response.status()));
      });
    }

    synchronized List<Download> received() {
      return List.copyOf(received);
    }

    Future<GrpcStatus> ended() {
      return ended.future();
    }

    Download await(Predicate<Download> condition) throws TimeoutException {
      Promise<Download> found = Promise.promise();
      synchronized (this) {
        received.stream().filter(condition).findFirst().ifPresentOrElse(found::complete, () -> waiters.add(
            new Waiter(condition, found)));
      }
      return found.future().await(TIMEOUT);
    }

    void cancel() {
      call.cancel();
    }

    private synchronized void receive(Download download) {
      received.add(download);
      waiters.removeIf(waiter -> waiter.condition().test(download) && waiter.found().tryComplete(download));
    }
  }
}
