package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.DeleteReferenceRequest;
import dev.cloudeko.artifacts.api.v1.DeleteReferenceResponse;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.PruneRequest;
import dev.cloudeko.artifacts.api.v1.PruneResponse;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.SetReferenceRequest;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ReferenceServiceTest extends ServiceTest {

  private Path jar;

  @BeforeEach
  void createJar() throws IOException {
    jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");
  }

  @Test
  void pointsAReferenceAtAnArtifactItHas() throws TimeoutException {
    start();
    download(pathRequest(jar));

    Reference reference = callForMessage(ArtifactServiceGrpcClient.SetReference, setRequest("weather/1.4.0", HELLO));

    assertThat(reference.getName()).isEqualTo("weather/1.4.0");
    assertThat(reference.getDigest()).isEqualTo(HELLO);
  }

  @Test
  void failsToPointAReferenceAtAnArtifactItDoesNotHave() throws TimeoutException {
    start();

    Answer<Reference> answer = call(ArtifactServiceGrpcClient.SetReference, setRequest("weather/1.4.0", OTHER));

    assertStatus(answer, GrpcStatus.NOT_FOUND, "Artifact '" + OTHER + "' is not in the store.");
  }

  @Test
  void failsWithANameThatIsNotAReference() throws TimeoutException {
    start();

    Answer<Reference> answer = call(ArtifactServiceGrpcClient.SetReference, setRequest("weather 1.4.0", HELLO));

    assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "Reference 'weather 1.4.0' is not 1 to 253 letters, digits, "
        + "'.', '_', '-' and '/', starting with a letter or a digit.");
  }

  @Test
  void listsTheReferencesThatStartWithAPrefix() throws TimeoutException {
    start();
    download(pathRequest(jar, "weather/1.4.0", "weather/latest", "frontend/2.0.0"));

    List<Reference> references = callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest
        .newBuilder().setPrefix("weather/").build()).getReferencesList();

    assertThat(references).extracting(Reference::getName, Reference::getDigest).containsExactly(tuple(
        "weather/1.4.0", HELLO), tuple("weather/latest", HELLO));
  }

  @Test
  void deletesAReferenceAndThenNothing() throws TimeoutException {
    start();
    download(pathRequest(jar, "weather/1.4.0"));

    Answer<DeleteReferenceResponse> deleted = call(ArtifactServiceGrpcClient.DeleteReference, deleteRequest(
        "weather/1.4.0"));
    Answer<DeleteReferenceResponse> again = call(ArtifactServiceGrpcClient.DeleteReference, deleteRequest(
        "weather/1.4.0"));

    assertThat(deleted.status()).isEqualTo(GrpcStatus.OK);
    assertThat(again.status()).isEqualTo(GrpcStatus.OK);
    assertThat(callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest.getDefaultInstance())
        .getReferencesList()).isEmpty();
  }

  @Nested
  class Prune {

    @Test
    void deletesEveryArtifactWithoutAReference() throws IOException, TimeoutException {
      start();
      download(pathRequest(jar, "weather/1.4.0"));
      Download other = download(pathRequest(Files.writeString(folder.resolve("weather-1.3.0.jar"), "world")));

      PruneResponse pruned = callForMessage(ArtifactServiceGrpcClient.Prune, PruneRequest.getDefaultInstance());

      assertThat(pruned.getDeletedList()).containsExactly(other.getDigest());
      assertThat(pruned.getFreedBytes()).isEqualTo(5);
      assertThat(getFolder(other.getDigest()).getParent()).doesNotExist();
      assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
    }

    @Test
    void deletesAnArtifactOnceItsLastReferenceIsDeleted() throws TimeoutException {
      start();
      download(pathRequest(jar, "weather/1.4.0"));
      call(ArtifactServiceGrpcClient.DeleteReference, deleteRequest("weather/1.4.0"));

      PruneResponse pruned = callForMessage(ArtifactServiceGrpcClient.Prune, PruneRequest.getDefaultInstance());

      assertThat(pruned.getDeletedList()).containsExactly(HELLO);
      assertThat(getFolder(HELLO).getParent()).doesNotExist();
    }

    @Test
    void deletesAFolderThatIsNotAWholeArtifact() throws IOException, TimeoutException {
      Files.writeString(Files.createDirectories(getFolder(OTHER)).resolve("weather-1.4.0.jar"), "hel");
      start();

      PruneResponse pruned = callForMessage(ArtifactServiceGrpcClient.Prune, PruneRequest.getDefaultInstance());

      assertThat(pruned.getDeletedList()).containsExactly(OTHER);
      assertThat(getFolder(OTHER).getParent()).doesNotExist();
    }
  }

  private SetReferenceRequest setRequest(String name, String digest) {
    return SetReferenceRequest.newBuilder().setName(name).setDigest(digest).build();
  }

  private DeleteReferenceRequest deleteRequest(String name) {
    return DeleteReferenceRequest.newBuilder().setName(name).build();
  }
}
