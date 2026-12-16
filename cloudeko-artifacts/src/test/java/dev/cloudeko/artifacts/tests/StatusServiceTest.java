package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
import dev.cloudeko.artifacts.api.v1.GetStatusRequest;
import dev.cloudeko.artifacts.api.v1.GetStatusResponse;
import java.io.IOException;
import java.net.SocketException;
import java.nio.file.Files;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class StatusServiceTest extends ServiceTest {

  @Test
  void returnsItsVersionAndWhatItHolds() throws IOException, TimeoutException {
    start();
    download(pathRequest(Files.writeString(folder.resolve("weather-1.4.0.jar"), "hello")));

    GetStatusResponse status = callForMessage(ArtifactServiceGrpcClient.GetStatus, GetStatusRequest
        .getDefaultInstance());

    assertThat(status.getVersion()).matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?");
    assertThat(status.getArtifactCount()).isEqualTo(1);
    assertThat(status.getArtifactBytes()).isEqualTo(5);
    assertThat(status.getFreeBytes()).isPositive();
    assertThat(status.getQueuedDownloads()).isZero();
    assertThat(status.getRunningDownloads()).isZero();
  }

  @Test
  void closesItsSocketOnceItIsUndeployed() throws TimeoutException {
    start();

    stop();

    assertThat(socket).doesNotExist();
    assertThatThrownBy(() -> call(ArtifactServiceGrpcClient.GetStatus, GetStatusRequest.getDefaultInstance()))
        .isInstanceOf(SocketException.class);
  }
}
