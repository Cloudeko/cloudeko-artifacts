package dev.cloudeko.artifacts;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import sun.misc.Signal;

/**
 * The command {@code cloudeko-artifacts <DATA_DIR> <SOCKET>}. It deploys the {@link ArtifactServer} with its
 * artifacts in {@code <DATA_DIR>}, its socket at {@code <SOCKET>}, the proxy that {@code HTTP_PROXY},
 * {@code HTTPS_PROXY} and {@code NO_PROXY} of its environment name. It undeploys it on {@code SIGINT} or
 * {@code SIGTERM}, and the downloads that have not finished go on at its next start. It prints why the service cannot start to the standard error
 * stream. It exits with one of these codes:
 * <ul>
 * <li>0 when the service stopped after a signal</li>
 * <li>1 when the service cannot start</li>
 * <li>2 when the arguments are not two paths</li>
 * <li>128 plus the number of the signal when a second signal comes while the service stops</li>
 * </ul>
 */
public final class Main {

  private static final int FAILURE_EXIT_CODE = 1;
  private static final int USAGE_EXIT_CODE = 2;
  private static final int SIGNAL_EXIT_CODE_BASE = 128;

  private final Path dataDirectory;
  private final Path socket;

  Main(Path dataDirectory, Path socket) {
    this.dataDirectory = dataDirectory;
    this.socket = socket;
  }

  public static void main(String[] args) {
    if (args.length != 2) {
      System.err.println("Usage: cloudeko-artifacts <DATA_DIR> <SOCKET>");
      System.exit(USAGE_EXIT_CODE);
    }
    try {
      System.exit(new Main(Path.of(args[0]), Path.of(args[1])).run());
    } catch (InvalidPathException e) {
      System.err.println(e.getMessage());
      System.exit(USAGE_EXIT_CODE);
    }
  }

  /**
   * Runs the artifact service until a stop signal.
   *
   * @return the exit code
   */
  int run() {
    Promise<Void> stop = Promise.promise();
    handleStopSignal(new Signal("INT"), stop);
    handleStopSignal(new Signal("TERM"), stop);
    Vertx vertx = Vertx.vertx();
    Future<Void> run = vertx.deployVerticle(ArtifactServer.create(dataDirectory, socket, System.getenv()))
        .compose(deploymentId -> stop.future().compose(_ -> vertx.undeploy(deploymentId)));
    try {
      run.toCompletionStage().toCompletableFuture().join();
      return 0;
    } catch (CompletionException e) {
      System.err.println(e.getCause().getMessage());
      return FAILURE_EXIT_CODE;
    } finally {
      vertx.close().toCompletionStage().toCompletableFuture().join();
    }
  }

  private void handleStopSignal(Signal signal, Promise<Void> stop) {
    Signal.handle(signal, _ -> {
      if (!stop.tryComplete()) {
        Runtime.getRuntime().halt(SIGNAL_EXIT_CODE_BASE + signal.getNumber());
      }
    });
  }
}
