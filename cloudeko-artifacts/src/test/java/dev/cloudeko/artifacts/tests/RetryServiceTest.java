package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetryServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";

  private TestHttpServer server;

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
  }

  @Test
  void triesTheNextUrlWhenOneIsMissing() throws TimeoutException {
    start();

    Download download = download(httpRequest(HELLO, server.url("/missing.jar"), server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.getUrl()).isEqualTo(server.url(JAR));
    assertThat(download.getAttempts()).isEqualTo(2);
  }

  @Test
  void triesAUrlAgainAfterAServerError() throws TimeoutException {
    server.answerNext(JAR, request -> request.response().setStatusCode(503).end());
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.getAttempts()).isEqualTo(2);
  }

  @Test
  void goesOnFromTheBytesItReceived() throws TimeoutException {
    server.answerNext(JAR, request -> server.sendPart(request, 2).onSuccess(_ -> request.connection().close()));
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isEqualTo("bytes=2-");
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
  }

  @Test
  void startsOverWhenTheServerSendsTheWholeFile() throws TimeoutException {
    server.answerNext(JAR, request -> server.sendPart(request, 2).onSuccess(_ -> request.connection().close()));
    server.answerNext(JAR, request -> request.response().end("hello"));
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
  }

  @Test
  void failsAfterFourRoundsWithoutAByte() throws TimeoutException {
    for (int round = 0; round < 4; round++) {
      server.answerNext(JAR, request -> request.response().setStatusCode(503).end());
    }
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("Download of '" + server.url(JAR) + "' failed with HTTP status 503.");
    assertThat(download.getAttempts()).isEqualTo(4);
    assertThat(server.countRequests()).isEqualTo(4);
  }
}
