package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
import dev.cloudeko.artifacts.api.v1.GetDownloadRequest;
import dev.cloudeko.artifacts.api.v1.HttpSource;
import dev.cloudeko.artifacts.api.v1.ListArtifactsRequest;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.PruneRequest;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import io.vertx.core.Promise;
import io.vertx.grpc.common.GrpcStatus;
import java.util.List;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ComputedDigestServiceTest extends ServiceTest {

  private static final String JAR = "/weather-1.4.0.jar";
  private static final String WORLD = "sha256:486ea46224d1bb4fb680f34f7c9ad96a8f24ec88be73ea8e5a6c65260e9cb8a7";

  private TestHttpServer server;

  @BeforeEach
  void startServer() throws TimeoutException {
    server = new TestHttpServer(vertx);
    server.listen().await(TIMEOUT);
    server.serve(JAR, "hello");
  }

  @Test
  void storesTheFileUnderTheDigestItComputedAndReportsIt() throws TimeoutException {
    start();

    Download download = download(requestWithoutChecksum(server.url(JAR)).addReferences("weather/1.4.0").build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.hasChecksum()).isFalse();
    assertThat(download.getDigest()).isEqualTo(HELLO);
    assertThat(callForMessage(ArtifactServiceGrpcClient.GetDownload, GetDownloadRequest.newBuilder().setId(download
        .getId()).build()).getDigest()).isEqualTo(HELLO);
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
    assertThat(callForMessage(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder().setDigest(HELLO)
        .build()).getSource()).isEqualTo(server.url(JAR));
    assertThat(callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest.getDefaultInstance())
        .getReferencesList()).extracting(Reference::getName, Reference::getDigest).containsExactly(tuple(
            "weather/1.4.0", HELLO));
  }

  @Test
  void downloadsTheSameUrlAgainIntoTheSameArtifact() throws TimeoutException {
    start();
    Download first = download(requestWithoutChecksum(server.url(JAR)).build());

    Download second = download(requestWithoutChecksum(server.url(JAR)).build());

    assertThat(second.getId()).isNotEqualTo(first.getId());
    assertThat(second.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(second.getDigest()).isEqualTo(HELLO);
    assertThat(server.countRequests()).isEqualTo(2);
    assertThat(listDigests()).containsExactly(HELLO);
  }

  @Test
  void joinsNoOtherDownloadOfTheSameUrl() throws TimeoutException {
    Promise<Void> release = Promise.promise();
    server.answerNext(JAR, request -> release.future().onSuccess(_ -> server.respond(request)));
    start();
    Download first = startDownload(requestWithoutChecksum(server.url(JAR)).build());

    Download second = startDownload(requestWithoutChecksum(server.url(JAR)).build());
    release.complete();

    assertThat(second.getId()).isNotEqualTo(first.getId());
    assertThat(awaitFinished(first.getId()).getDigest()).isEqualTo(HELLO);
    assertThat(awaitFinished(second.getId()).getDigest()).isEqualTo(HELLO);
    assertThat(listDigests()).containsExactly(HELLO);
  }

  @Test
  void reportsANewDigestOnceTheFileAtTheUrlChanged() throws TimeoutException {
    start();
    download(requestWithoutChecksum(server.url(JAR)).build());
    server.serve(JAR, "world");

    Download download = download(requestWithoutChecksum(server.url(JAR)).build());

    assertThat(download.getDigest()).isEqualTo(WORLD);
    assertThat(listDigests()).containsExactlyInAnyOrder(HELLO, WORLD);
  }

  @Test
  void succeedsAtOnceWhenTheDigestItReportedIsGivenAsTheChecksum() throws TimeoutException {
    start();
    String digest = download(requestWithoutChecksum(server.url(JAR)).build()).getDigest();

    Download pinned = startDownload(httpRequest(digest, server.url(JAR)).build());

    assertThat(pinned.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(pinned.getChecksum()).isEqualTo(HELLO);
    assertThat(server.countRequests()).isEqualTo(1);
  }

  @Test
  void stillFailsWithTheDigestItReportedOnceTheFileChanged() throws TimeoutException {
    start();
    String digest = download(requestWithoutChecksum(server.url(JAR)).build()).getDigest();
    callForMessage(ArtifactServiceGrpcClient.Prune, PruneRequest.getDefaultInstance());
    server.serve(JAR, "world");

    Download pinned = download(httpRequest(digest, server.url(JAR)).build());

    assertThat(pinned.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(pinned.getError()).isEqualTo("Download of '" + server.url(JAR) + "' has digest '" + WORLD
        + "', not its checksum '" + HELLO + "'.");
    assertThat(listDigests()).isEmpty();
  }

  @Test
  void failsWithoutADigestWhenTheServerFails() throws TimeoutException {
    start();

    Download download = download(requestWithoutChecksum(server.url("/missing.jar")).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("Download of '" + server.url("/missing.jar") + "' failed with HTTP "
        + "status 404.");
    assertThat(download.getDigest()).isEmpty();
    assertThat(listDigests()).isEmpty();
    assertThat(dataDirectory.resolve("tmp").resolve(download.getId())).doesNotExist();
  }

  @Test
  void startsTheFileOverAfterADroppedConnection() throws TimeoutException {
    server.answerNext(JAR, request -> server.sendPart(request, 2).onSuccess(_ -> request.connection().close()));
    start();

    Download download = download(requestWithoutChecksum(server.url(JAR)).build());

    assertThat(download.getDigest()).isEqualTo(HELLO);
    assertThat(download.getAttempts()).isEqualTo(2);
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
  }

  @Test
  void failsAfterFourRoundsThatEachReceivedPartOfTheFile() throws TimeoutException {
    for (int round = 0; round < 4; round++) {
      server.answerNext(JAR, request -> server.sendPart(request, 2).onSuccess(_ -> request.connection().close()));
    }
    start();

    Download download = download(requestWithoutChecksum(server.url(JAR)).build());

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getAttempts()).isEqualTo(4);
    assertThat(server.countRequests()).isEqualTo(4);
  }

  @Test
  void startsTheFileOverAfterARestart() throws TimeoutException {
    server.answerNext(JAR, request -> server.sendPart(request, 2));
    start();
    Download started = startDownload(requestWithoutChecksum(server.url(JAR)).build());
    watch(download -> download.getReceivedBytes() == 2, started.getId()).await(TIMEOUT);

    restart();

    Download download = awaitFinished(started.getId());
    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.getDigest()).isEqualTo(HELLO);
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(server.nextRequest().await(TIMEOUT).headers().get("Range")).isNull();
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
  }

  @Test
  void refusesAnEmptyChecksum() throws TimeoutException {
    start();

    Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, httpRequest("", server.url(JAR)).build());

    assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "Digest '' is not 'sha256:' and 64 lowercase hex digits.");
  }

  private StartDownloadRequest.Builder requestWithoutChecksum(String... urls) {
    return StartDownloadRequest.newBuilder().setHttp(HttpSource.newBuilder().addAllUrls(List.of(urls)));
  }

  private List<String> listDigests() throws TimeoutException {
    return callForMessage(ArtifactServiceGrpcClient.ListArtifacts, ListArtifactsRequest.getDefaultInstance())
        .getArtifactsList().stream().map(Artifact::getDigest).toList();
  }
}
