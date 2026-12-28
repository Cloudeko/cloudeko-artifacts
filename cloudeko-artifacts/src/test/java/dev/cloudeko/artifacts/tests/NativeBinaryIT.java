package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirDeletionStrategy;

class NativeBinaryIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private final Path binary = Path.of(System.getProperty("cloudeko.artifacts.binary"));

  @TempDir(deletionStrategy = TempDirDeletionStrategy.IgnoreFailures.class)
  private Path folder;

  private Process process;

  @AfterEach
  void stopBinary() throws InterruptedException, ExecutionException, TimeoutException {
    if (process != null) {
      process.destroyForcibly();
      process.onExit().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }
  }

  @Test
  void exitsWithTwoWithoutArguments() throws IOException, InterruptedException, ExecutionException,
      TimeoutException {
    process = new ProcessBuilder(binary.toString()).inheritIO().start();

    int exitCode = process.onExit().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS).exitValue();

    assertThat(exitCode).isEqualTo(2);
  }

  @Test
  void createsItsDataFolderAndOpensItsSocket() throws IOException, InterruptedException {
    Path socket = start();

    assertThat(folder.resolve("data")).isDirectory();
    assertThat(socket).exists();
  }

  @Test
  @EnabledOnOs({ OS.LINUX, OS.MAC })
  void exitsWithZeroOnSigterm() throws IOException, InterruptedException, ExecutionException, TimeoutException {
    start();

    process.destroy();
    int exitCode = process.onExit().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS).exitValue();

    assertThat(exitCode).isZero();
  }

  private Path start() throws IOException, InterruptedException {
    Path socketFolder = Files.createDirectory(folder.resolve("socket"));
    Path socket = socketFolder.resolve("artifacts.sock");
    try (WatchService watcher = socketFolder.getFileSystem().newWatchService()) {
      socketFolder.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
      process = new ProcessBuilder(binary.toString(), folder.resolve("data").toString(), socket.toString())
          .inheritIO()
          .start();
      assertThat(watcher.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).as("the socket after %s", TIMEOUT).isNotNull();
    }
    return socket;
  }
}
