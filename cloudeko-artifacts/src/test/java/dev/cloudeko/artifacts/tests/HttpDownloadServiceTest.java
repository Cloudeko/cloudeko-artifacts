package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.CancelDownloadRequest;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
import dev.cloudeko.artifacts.api.v1.GetDownloadRequest;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.Login;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import io.vertx.core.Promise;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class HttpDownloadServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";

  private TestHttpServer server;

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
  }

  @Test
  void downloadsAFileAndCountsItsBytes() throws TimeoutException {
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.getReceivedBytes()).isEqualTo(5);
    assertThat(download.getTotalBytes()).isEqualTo(5);
    assertThat(download.getAttempts()).isEqualTo(1);
    assertThat(download.getUrl()).isEqualTo(server.url(JAR));
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
    assertThat(callForMessage(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder().setDigest(HELLO)
        .build()).getSource()).isEqualTo(server.url(JAR));
  }

  @Test
  void succeedsAtOnceForAChecksumItHas() throws TimeoutException {
    start();
    Download first = download(httpRequest(HELLO, server.url(JAR)).build());

    Download second = startDownload(httpRequest(HELLO, server.url(JAR)).addReferences("weather/1.4.0").build());

    assertThat(second.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(second.getId()).isNotEqualTo(first.getId());
    assertThat(server.countRequests()).isEqualTo(1);
    assertThat(callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest.getDefaultInstance())
        .getReferencesList()).extracting(Reference::getName, Reference::getDigest).containsExactly(tuple(
            "weather/1.4.0", HELLO));
  }

  @Test
  void joinsTheDownloadOfTheSameChecksum() throws TimeoutException {
    Promise<Void> release = Promise.promise();
    server.answerNext(JAR, request -> release.future().onSuccess(_ -> server.respond(request)));
    start();
    Download first = startDownload(httpRequest(HELLO, server.url(JAR)).addReferences("weather/1.4.0").build());

    Download second = startDownload(httpRequest(HELLO, server.url(JAR)).addReferences("weather/latest").build());
    release.complete();

    assertThat(second.getId()).isEqualTo(first.getId());
    assertThat(awaitFinished(first.getId()).getReferencesList()).containsExactly("weather/1.4.0", "weather/latest");
    assertThat(server.countRequests()).isEqualTo(1);
  }

  @Test
  void failsWhenTheFileIsNotItsChecksum() throws TimeoutException {
    start();

    Download download = download(httpRequest(OTHER, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("Download of '" + server.url(JAR) + "' has digest '" + HELLO
        + "', not its checksum '" + OTHER + "'.");
    assertThat(dataDirectory.resolve("tmp").resolve(download.getId())).doesNotExist();
  }

  @Test
  void failsAfterTenRedirects() throws TimeoutException {
    for (int i = 0; i < 11; i++) {
      server.answerNext(JAR, request -> request.response().setStatusCode(302).putHeader("Location", server.url(JAR))
          .end());
    }
    start();

    Download download = download(httpRequest(HELLO, server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("Download of '" + server.url(JAR) + "' was redirected more than 10 "
        + "times.");
    assertThat(server.countRequests()).isEqualTo(11);
  }

  @Nested
  class Refused {

    @Test
    void aUrlThatIsNotHttp() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, httpRequest(HELLO,
          "ftp://example.com/weather.jar").build());

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "URL 'ftp://example.com/weather.jar' is not an http or "
          + "https URL with a host.");
    }

    @Test
    void aUrlWithALoginInIt() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, httpRequest(HELLO,
          "https://acme:s3cr3t@example.com/weather.jar").build());

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "A URL of the source has a login in it, which belongs in "
          + "'login'.");
    }

    @Test
    void aUrlThatDoesNotEndWithTheNameOfAFile() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, httpRequest(HELLO,
          "https://example.com/weather%00.jar").build());

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "URL 'https://example.com/weather%00.jar' does not end with "
          + "the name of a file.");
    }

    @Test
    void aSourceWithoutAUrl() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, httpRequest(HELLO).build());

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "The source has no URL.");
    }
  }

  @Nested
  class WithALogin {

    private final List<String> logLines = new CopyOnWriteArrayList<>();
    private final Handler logHandler = new Handler() {

      @Override
      public void publish(LogRecord record) {
        logLines.add(record.getMessage());
      }

      @Override
      public void flush() {
      }

      @Override
      public void close() {
      }
    };

    @BeforeEach
    void addLogHandler() {
      Logger.getLogger("").addHandler(logHandler);
    }

    @AfterEach
    void removeLogHandler() {
      Logger.getLogger("").removeHandler(logHandler);
    }

    @Test
    void keepsTheLoginOutOfTheDownloadItsFileAndTheLogs() throws IOException, TimeoutException {
      server.answerNext(JAR, request -> request.response().setStatusCode(401).end());
      start();

      Download download = download(withLogin(httpRequest(HELLO, server.url(JAR))));

      assertThat(server.nextRequest().await(TIMEOUT).headers().get("Authorization")).isEqualTo("Basic " + Base64
          .getEncoder().encodeToString("acme:s3cr3t".getBytes(StandardCharsets.UTF_8)));
      assertThat(download.getError()).isEqualTo("Download of '" + server.url(JAR) + "' failed with HTTP status 401.");
      assertThat(download.getHasLogin()).isTrue();
      assertThat(download.toString()).doesNotContain("s3cr3t");
      assertThat(new String(Files.readAllBytes(dataDirectory.resolve("downloads").resolve(download.getId() + ".pb")),
          StandardCharsets.ISO_8859_1)).doesNotContain("s3cr3t").doesNotContain("acme");
      assertThat(logLines).isNotEmpty().noneMatch(line -> line.contains("s3cr3t"));
    }

    @Test
    void sendsTheLoginOnlyToTheOriginOfItsUrl() throws TimeoutException {
      TestHttpServer mirror = new TestHttpServer(vertx);
      mirror.listen().await(TIMEOUT);
      mirror.serve(JAR, "hello");
      server.answerNext(JAR, request -> request.response().setStatusCode(302).putHeader("Location", mirror.url(JAR))
          .end());
      start();

      Download download = download(withLogin(httpRequest(HELLO, server.url(JAR))));

      assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
      assertThat(server.nextRequest().await(TIMEOUT).headers().get("Authorization")).isNotNull();
      assertThat(mirror.nextRequest().await(TIMEOUT).headers().get("Authorization")).isNull();
    }
  }

  private StartDownloadRequest withLogin(StartDownloadRequest.Builder request) {
    request.getHttpBuilder().setLogin(Login.newBuilder().setUsername("acme").setPassword("s3cr3t"));
    return request.build();
  }

  @Nested
  class Cancel {

    @Test
    void stopsTheDownloadAndDeletesWhatItReceived() throws TimeoutException {
      server.answerNext(JAR, _ -> {
      });
      start();
      Download started = startDownload(httpRequest(HELLO, server.url(JAR)).build());
      server.nextRequest().await(TIMEOUT);

      Download cancelled = callForMessage(ArtifactServiceGrpcClient.CancelDownload, CancelDownloadRequest
          .newBuilder().setId(started.getId()).build());

      assertThat(cancelled.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_CANCELLED);
      assertThat(callForMessage(ArtifactServiceGrpcClient.GetDownload, GetDownloadRequest.newBuilder().setId(started
          .getId()).build()).getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_CANCELLED);
      assertThat(dataDirectory.resolve("tmp").resolve(started.getId())).doesNotExist();
    }

    @Test
    void failsForADownloadThatHasFinished() throws TimeoutException {
      start();
      Download download = download(httpRequest(HELLO, server.url(JAR)).build());

      Answer<Download> answer = call(ArtifactServiceGrpcClient.CancelDownload, CancelDownloadRequest.newBuilder()
          .setId(download.getId()).build());

      assertStatus(answer, GrpcStatus.FAILED_PRECONDITION, "Download '" + download.getId() + "' has finished.");
    }

    @Test
    void failsForADownloadThatDoesNotExist() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.CancelDownload, CancelDownloadRequest.newBuilder()
          .setId("a-made-up-download").build());

      assertStatus(answer, GrpcStatus.NOT_FOUND, "Download 'a-made-up-download' does not exist.");
    }
  }
}
