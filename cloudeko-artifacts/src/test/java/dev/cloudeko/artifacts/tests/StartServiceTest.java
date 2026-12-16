package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.GetStatusRequest;
import io.vertx.core.file.FileSystemException;
import io.vertx.grpc.common.GrpcStatus;
import java.io.IOException;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class StartServiceTest extends ServiceTest {

  @Test
  void replacesAFileLeftAtThePathOfItsSocket() throws IOException, TimeoutException {
    Files.writeString(socket, "left by a crash");

    start();

    assertThat(call(ArtifactServiceGrpcClient.GetStatus, GetStatusRequest.getDefaultInstance()).status())
        .isEqualTo(GrpcStatus.OK);
  }

  @Test
  void failsWhenItsDataFolderIsAFile() throws IOException {
    Files.writeString(dataDirectory, "not a folder");

    assertThatThrownBy(this::start).isInstanceOf(FileSystemException.class)
        .hasMessageStartingWith("Data folder '" + dataDirectory + "' cannot be created: ");
  }

  @Test
  void failsWhenTheFileOfADownloadCannotBeRead() throws IOException {
    Path file = Files.writeString(Files.createDirectories(dataDirectory.resolve("downloads")).resolve("broken.pb"),
        "not a download");

    assertThatThrownBy(this::start).isInstanceOf(FileSystemException.class)
        .hasMessageStartingWith("Download file '" + file + "' cannot be read: ");
    assertThat(socket).doesNotExist();
  }

  @Test
  void failsWhenTheFolderOfItsSocketIsMissing() {
    socket = folder.resolve("missing/artifacts.sock");

    assertThatThrownBy(this::start).isInstanceOf(SocketException.class)
        .hasMessage("Socket '" + socket + "' cannot be opened: No such file or directory");
  }

  @Test
  void failsWithAProxyThatIsNotHttpWithoutItsPassword() {
    environment = Map.of("HTTPS_PROXY", "socks5://acme:s3cr3t@proxy.example.com:1080");

    assertThatThrownBy(this::start).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Variable 'HTTPS_PROXY' is not the URL of an HTTP proxy.");
    assertThat(socket).doesNotExist();
  }
}
