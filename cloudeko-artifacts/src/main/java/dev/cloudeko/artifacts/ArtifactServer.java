package dev.cloudeko.artifacts;

import dev.cloudeko.artifacts.impl.ArtifactServerImpl;
import io.vertx.core.Deployable;
import java.nio.file.Path;
import java.util.Map;

/**
 * The artifact service, served as {@code cloudeko.artifacts.v1.ArtifactService} on a Unix domain socket: a store of
 * files kept by their digest, and the downloads that fill it. Its callers read the files where they are, and never
 * write them.
 *
 * <h2><a id="folder">The data folder</a></h2>
 *
 * <p>
 * The service keeps everything in its data folder, and creates what is missing:
 * <ul>
 * <li>{@code sha256/<hex>/files/}: the read-only files of each artifact, and {@code sha256/<hex>/artifact.pb}, its
 * record. An artifact is whole or absent</li>
 * <li>{@code references}: the references, a line for each</li>
 * <li>{@code downloads/<id>.pb}: each download, kept for 24 hours after it finished</li>
 * <li>{@code tmp/<id>/}: what a download that has not finished has received</li>
 * </ul>
 * A restart keeps all of it, and every download that had not finished goes on, except one whose source has a login,
 * which fails, as the service never stores a login.
 *
 * <h2><a id="lifecycle">Deploying and undeploying</a></h2>
 *
 * <p>
 * Deploying the service runs these steps in order, and stops at the first that fails:
 * <ol>
 * <li>It reads its proxy from {@code HTTP_PROXY}, {@code HTTPS_PROXY} and {@code NO_PROXY} of the environment it was
 * given.</li>
 * <li>It creates the data folder when it is missing.</li>
 * <li>It reads the records of its artifacts, its references and its downloads, and queues again the downloads that
 * had not finished.</li>
 * <li>It deletes a file at the path of the socket, such as the socket of a run that crashed, and opens the
 * socket.</li>
 * </ol>
 * The service opens its socket only once it is ready, so a caller that connects gets a service that is ready.
 * Undeploying it stops its downloads, keeps what they received, closes the socket and deletes its file. Every program
 * that can connect to the socket can call the service.
 *
 * <h2><a id="threads">Threads</a></h2>
 *
 * <p>
 * The service keeps its state on the context it is deployed on. Reading, writing, hashing, copying and unpacking files
 * run on worker threads, never on an event loop. At most 3 downloads run at a time.
 *
 * @apiNote The command {@code cloudeko-artifacts} deploys the service, and undeploys it on {@code SIGTERM}:
 *
 * <pre>{@code
 * vertx.deployVerticle(ArtifactServer.create(Path.of("/var/lib/cloudeko/artifacts"),
 *     Path.of("/var/lib/cloudeko/artifacts/artifacts.sock"), System.getenv()));
 * }</pre>
 *
 * @see Main
 */
public interface ArtifactServer extends Deployable {

  /**
   * Creates the artifact service. Deploying it fails with:
   * <ul>
   * <li>{@link IllegalArgumentException} naming the variable when {@code HTTP_PROXY} or {@code HTTPS_PROXY} is not the
   * URL of an HTTP proxy. The message never has the value, which can hold a password</li>
   * <li>{@link io.vertx.core.file.FileSystemException} naming the data folder when it cannot be created, such as when
   * it is a file, or naming the file of a download or the references when it cannot be read</li>
   * <li>{@link java.net.SocketException} naming the socket when its folder is missing, when its path has more than
   * 106 bytes on Linux, or when it cannot be opened</li>
   * </ul>
   *
   * @param dataDirectory the folder of the artifacts, which the service creates when it is missing
   * @param socket the path of the Unix domain socket, in a folder that exists
   * @param environment the environment the service reads its proxy from, such as {@link System#getenv()}
   * @return the artifact service, not deployed yet
   * @throws NullPointerException when an argument is {@code null}
   */
  static ArtifactServer create(Path dataDirectory, Path socket, Map<String, String> environment) {
    return new ArtifactServerImpl(dataDirectory, socket, environment);
  }
}
