package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.WatchDownloadsRequest;
import io.vertx.grpc.common.GrpcStatus;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WatchServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";

  private TestHttpServer server;

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
  }

  @Test
  void watchesADownloadUntilItFinishes() throws TimeoutException {
    server.answerNext(JAR, request -> vertx.setTimer(200, _ -> server.respond(request)));
    start();
    String id = startDownload(httpRequest(HELLO, server.url(JAR)).build()).getId();

    Answer<Download> answer = call(ArtifactServiceGrpcClient.WatchDownloads, WatchDownloadsRequest.newBuilder()
        .addIds(id).build());

    assertThat(answer.status()).as(answer.message()).isEqualTo(GrpcStatus.OK);
    assertThat(answer.messages().getFirst().getState()).isNotEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(answer.messages().getLast().getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
  }
}
