package dev.cloudeko.artifacts.tests;

import static java.nio.file.attribute.PosixFilePermission.GROUP_READ;
import static java.nio.file.attribute.PosixFilePermission.OTHERS_READ;
import static java.nio.file.attribute.PosixFilePermission.OWNER_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import dev.cloudeko.artifacts.api.v1.ListReferencesRequest;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeoutException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class PathDownloadServiceTest extends ServiceTest {

  @Test
  void storesAFileInAReadOnlyFolderNamedByItsDigest() throws IOException, TimeoutException {
    start();
    Path jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");

    Download download = download(pathRequest(jar));

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_SUCCEEDED);
    assertThat(download.getDigest()).isEqualTo(HELLO);
    assertThat(getFolder(HELLO).resolve("weather-1.4.0.jar")).hasContent("hello");
    assertThatThrownBy(() -> Files.writeString(getFolder(HELLO).resolve("weather-1.4.0.jar"), "changed"))
        .isInstanceOf(AccessDeniedException.class);
    assertThat(dataDirectory.resolve("tmp").resolve(download.getId())).doesNotExist();
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void letsEveryoneReadAStoredFileAndNobodyWriteIt() throws IOException, TimeoutException {
    start();
    Path jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");

    download(pathRequest(jar));

    assertThat(Files.getPosixFilePermissions(getFolder(HELLO).resolve("weather-1.4.0.jar")))
        .containsExactlyInAnyOrder(OWNER_READ, GROUP_READ, OTHERS_READ);
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void setsTheReadOnlyAttributeOfAStoredFileOnWindows() throws IOException, TimeoutException {
    start();
    Path jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");

    download(pathRequest(jar));

    assertThat(Files.getAttribute(getFolder(HELLO).resolve("weather-1.4.0.jar"), "dos:readonly")).isEqualTo(true);
  }

  @Test
  void storesTheFilesOfAFolder() throws IOException, TimeoutException {
    start();
    Path build = Files.createDirectories(folder.resolve("build/lib"));
    Files.writeString(build.resolve("weather.jar"), "hello");

    Download download = download(pathRequest(build.getParent()));

    assertThat(getFolder(download.getDigest()).resolve("lib/weather.jar")).hasContent("hello");
  }

  @Test
  void storesTheContentOfAnArchive() throws IOException, TimeoutException {
    start();
    Path zip = folder.resolve("weather-1.4.0.zip");
    try (OutputStream file = Files.newOutputStream(zip); ZipOutputStream archive = new ZipOutputStream(file)) {
      archive.putNextEntry(new ZipEntry("bin/weather"));
      archive.write("hello".getBytes(StandardCharsets.UTF_8));
    }

    Download download = download(pathRequest(zip));

    assertThat(getFolder(download.getDigest()).resolve("bin/weather")).hasContent("hello");
    assertThat(getFolder(download.getDigest()).resolve("weather-1.4.0.zip")).doesNotExist();
  }

  @Test
  void setsTheReferencesItWasStartedWith() throws IOException, TimeoutException {
    start();
    Path jar = Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello");

    download(pathRequest(jar, "weather/1.4.0", "weather/latest"));

    assertThat(callForMessage(ArtifactServiceGrpcClient.ListReferences, ListReferencesRequest.getDefaultInstance())
        .getReferencesList()).extracting(Reference::getName, Reference::getDigest).containsExactly(
            tuple("weather/1.4.0", HELLO), tuple(
                "weather/latest", HELLO));
  }

  @Test
  void failsWithAPathThatCannotBeRead() throws TimeoutException {
    start();
    Path missing = folder.resolve("weather-1.5.0.jar");

    Download download = download(pathRequest(missing));

    assertThat(download.getState()).isEqualTo(DownloadState.DOWNLOAD_STATE_FAILED);
    assertThat(download.getError()).isEqualTo("Path '" + missing + "' of the source cannot be read.");
  }

  @Nested
  class Refused {

    @Test
    void aRequestWithoutASource() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, StartDownloadRequest
          .getDefaultInstance());

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "The request has no source: neither 'http' nor 'path'.");
    }

    @Test
    void aPathThatIsNotAbsolute() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, pathRequest(Path.of(
          "weather-1.4.0.jar")));

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "Path 'weather-1.4.0.jar' of the source is not an absolute "
          + "path that names a file or folder.");
    }

    @Test
    void aReferenceThatIsNotAName() throws TimeoutException {
      start();

      Answer<Download> answer = call(ArtifactServiceGrpcClient.StartDownload, pathRequest(folder, "-weather"));

      assertStatus(answer, GrpcStatus.INVALID_ARGUMENT, "Reference '-weather' is not 1 to 253 letters, digits, "
          + "'.', '_', '-' and '/', starting with a letter or a digit.");
    }
  }
}
