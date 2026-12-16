package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
import dev.cloudeko.artifacts.api.v1.GetDownloadRequest;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.Login;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RestartServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";

  private TestHttpServer server;

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
  }

  @Test
  void goesOnWithADownloadFromTheBytesItReceived() throws TimeoutException {
    server.answerNext(JAR, request -> server.sendPart(request, 2));
    start();
    Download started = startDownload(httpRequest(HELLO, server.url(JAR)).build());
    watch(download -> download.getReceivedBytes() == 2, started.getId()).await(TIMEOUT);

    restart();

    assertThat(awaitFinished(started.getId()).getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isEqualTo("bytes=2-");
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
  }

  @Test
  void failsADownloadWithALogin() throws TimeoutException {
    server.answerNext(JAR, _ -> {
    });
    start();
    StartDownloadRequest.Builder request = httpRequest(HELLO, server.url(JAR));
    request.getHttpBuilder().setLogin(Login.newBuilder().setUsername("acme").setPassword("s3cr3t"));
    Download started = startDownload(request.build());
    server.nextRequest().await(TIMEOUT);

    restart();

    Download download = callForMessage(ArtifactServiceGrpcClient.GetDownload, GetDownloadRequest.newBuilder().setId(
        started.getId()).build());
    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("The service restarted, and it never stores the login of a download. "
        + "Start the download again.");
    assertThat(server.countRequests()).isEqualTo(1);
  }

  @Test
  void keepsItsArtifactsAndReferences() throws IOException, TimeoutException {
    start();
    download(pathRequest(Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello"), "weather/1.4.0"));
    Artifact artifact = callForMessage(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder()
        .setDigest(HELLO).build());

    restart();

    assertThat(callForMessage(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder().setDigest(HELLO)
        .build())).isEqualTo(artifact);
    assertThat(callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest.getDefaultInstance())
        .getReferencesList()).extracting(Reference::getName).containsExactly("weather/1.4.0");
  }

  @Test
  void deletesWhatNoDownloadKeepsInTmp() throws IOException, TimeoutException {
    Path stray = Files.createDirectories(dataDirectory.resolve("tmp/stray/download"));

    start();

    assertThat(stray.getParent()).doesNotExist();
  }
}
