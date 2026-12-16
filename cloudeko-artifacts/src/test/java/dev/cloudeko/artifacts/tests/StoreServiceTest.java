package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
import dev.cloudeko.artifacts.api.v1.ListArtifactsRequest;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactRequest;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactResponse;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class StoreServiceTest extends ServiceTest {

  private Path jar;

  @BeforeEach
  void createJar() throws IOException {
    jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");
  }

  @Test
  void getsAnArtifactItHas() throws TimeoutException {
    start();
    download(pathRequest(jar));

    Artifact artifact = callForMessage(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder()
        .setDigest(HELLO).build());

    assertThat(artifact.getDigest()).isEqualTo(HELLO);
    assertThat(Path.of(artifact.getFolder())).isEqualTo(getFolder(HELLO));
    assertThat(artifact.getSizeBytes()).isEqualTo(5);
    assertThat(artifact.getSource()).isEqualTo(jar.toString());
    assertThat(artifact.getContentDigest()).startsWith("sha256:").isNotEqualTo(HELLO);
    assertThat(artifact.hasCreatedAt()).as("has a creation time").isTrue();
  }

  @Test
  void failsToGetAnArtifactItDoesNotHave() throws TimeoutException {
    start();

    Answer<Artifact> answer = call(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder().setDigest(
        OTHER).build());

    assertStatus(answer, GrpcStatus.NOT_FOUND, "Artifact '" + OTHER + "' is not in the store.");
  }

  @Test
  void failsWithATextThatIsNotADigest() throws TimeoutException {
    start();

    Answer<Artifact> answer = call(ArtifactServiceGrpcClient.GetArtifact, GetArtifactRequest.newBuilder().setDigest(
        "sha256:2CF2").build());

    assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "Digest 'sha256:2CF2' is not 'sha256:' and 64 lowercase hex "
        + "digits.");
  }

  @Test
  void listsEveryArtifact() throws TimeoutException {
    start();
    download(pathRequest(jar));

    assertThat(callForMessage(ArtifactServiceGrpcClient.ListArtifacts, ListArtifactsRequest.getDefaultInstance())
        .getArtifactsList()).extracting(Artifact::getDigest).containsExactly(HELLO);
  }

  @Nested
  class Verify {

    @Test
    void findsAnArtifactIntact() throws TimeoutException {
      start();
      download(pathRequest(jar));

      VerifyArtifactResponse verified = callForMessage(ArtifactServiceGrpcClient.VerifyArtifact, VerifyArtifactRequest
          .newBuilder().setDigest(HELLO).build());

      assertThat(verified.getIntact()).as("intact").isTrue();
      assertThat(verified.getContentDigest()).isEqualTo(callForMessage(ArtifactServiceGrpcClient.GetArtifact,
          GetArtifactRequest.newBuilder().setDigest(HELLO).build()).getContentDigest());
    }

    @Test
    void findsAFileThatChanged() throws IOException, TimeoutException {
      start();
      download(pathRequest(jar));
      Path file = getFolder(HELLO).resolve("weather-1.4.0.jar");
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
      Files.writeString(file, "HELLO");

      VerifyArtifactResponse verified = callForMessage(ArtifactServiceGrpcClient.VerifyArtifact, VerifyArtifactRequest
          .newBuilder().setDigest(HELLO).build());

      assertThat(verified.getIntact()).as("intact").isFalse();
    }

    @Test
    void failsForAnArtifactItDoesNotHave() throws TimeoutException {
      start();

      Answer<VerifyArtifactResponse> answer = call(ArtifactServiceGrpcClient.VerifyArtifact, VerifyArtifactRequest
          .newBuilder().setDigest(OTHER).build());

      assertStatus(answer, GrpcStatus.NOT_FOUND, "Artifact '" + OTHER + "' is not in the store.");
    }
  }
}
