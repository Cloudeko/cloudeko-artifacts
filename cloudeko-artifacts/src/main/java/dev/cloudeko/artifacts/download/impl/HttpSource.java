package dev.cloudeko.artifacts.download.impl;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.StagedArtifact;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.file.FileProps;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientAgent;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.RequestOptions;
import io.vertx.ext.auth.authentication.UsernamePasswordCredentials;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/**
 * A file at one or more URLs, the same file at each, with the checksum it must have or none. It is received into one
 * file, {@code download/<name>} of the work folder, in rounds: a round tries each URL once, in order, and each
 * {@link HttpTransfer} goes on from the bytes the file has. A URL whose failure is not retryable is not tried again.
 * After a round in which every URL failed, it waits 1 s, 2 s, then 4 s, and fails after the 4th such round, or once no
 * URL is left. A round in which the file grew does not count. A file whose digest is not the checksum is deleted, and
 * that failure is retryable only when the transfer went on from bytes of an earlier one.
 *
 * <p>
 * Without a checksum, the digest of the artifact is the SHA-256 of the file received, and each transfer starts the file
 * over, since no checksum would catch a file made of two versions. So a round in which the file grew still counts.
 *
 * <p>
 * It writes its attempts, its waits and its last error into its download, and the bytes received about once a second.
 *
 * <p>
 * Its HTTP client gives up a connection after 30 s, and follows a redirect to the proxy that {@link DownloadProxy} finds
 * for the URL it goes to.
 */
final class HttpSource extends Source {

  private static final int MAX_FAILED_ROUNDS = 4;
  private static final Duration FIRST_DELAY = Duration.ofSeconds(1);
  private static final Duration PROGRESS_PERIOD = Duration.ofSeconds(1);
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

  private final DownloadProxy proxy;
  private final List<SourceUrl> urls;
  private final Digest checksum;
  private final UsernamePasswordCredentials login;
  private final List<SourceUrl> remainingUrls = new ArrayList<>();
  private DownloadStore downloads;
  private String id;
  private Path file;
  private HttpClient client;
  private HttpTransfer transfer;
  private Promise<Void> nextRound;
  private String lastError;
  private long reportedBytes;
  private int failedRounds;
  private boolean hasGrownThisRound;
  private boolean stopped;

  HttpSource(Vertx vertx, DownloadProxy proxy, List<String> urls, String checksum, UsernamePasswordCredentials login) {
    super(vertx);
    if (urls.isEmpty()) {
      throw new IllegalArgumentException("The source has no URL.");
    }
    this.proxy = proxy;
    this.urls = urls.stream().map(SourceUrl::new).toList();
    this.checksum = checksum == null ? null : new Digest(checksum);
    this.login = login;
  }

  @Override
  Download.Builder copyTo(Download.Builder download) {
    download.addAllUrls(urls.stream().map(SourceUrl::toString).toList()).setHasLogin(login != null);
    return checksum == null ? download : download.setChecksum(checksum.text());
  }

  @Override
  Future<StagedArtifact> fetch(Path workFolder, DownloadStore downloads, String id) {
    this.downloads = downloads;
    this.id = id;
    file = workFolder.resolve("download").resolve(urls.getFirst().fileName());
    client = vertx.httpClientBuilder()
        .with(new HttpClientOptions().setConnectTimeout((int) CONNECT_TIMEOUT.toMillis()))
        .withRedirectHandler(response -> {
          Future<RequestOptions> redirect = HttpClientAgent.DEFAULT_REDIRECT_HANDLER.apply(response);
          return redirect == null ? null
              : redirect.map(next -> next.setProxyOptions(proxy.find(URI.create(response
                  .request().absoluteURI()).resolve(response.getHeader(HttpHeaders.LOCATION))).orElse(null)));
        })
        .build();
    remainingUrls.addAll(urls);
    long progressTimer = vertx.setPeriodic(PROGRESS_PERIOD.toMillis(), _ -> reportProgress());
    return vertx.fileSystem().mkdirs(file.getParent().toString())
        .compose(_ -> tryUrl(0))
        .andThen(_ -> vertx.cancelTimer(progressTimer))
        .eventually(client::close)
        .compose(digest -> stopped
            ? Future.failedFuture(new CancellationException())
            : stageFile(file, workFolder).map(staged -> new StagedArtifact(staged, digest, transfer.url().toString())));
  }

  @Override
  void stop() {
    stopped = true;
    if (nextRound != null) {
      nextRound.tryFail(new CancellationException());
    }
    if (client != null) {
      client.close();
    }
  }

  /**
   * Transfers the file from the URL at an index of the URLs left, and the next ones after it. The last transfer is the
   * one that received the file.
   *
   * @return the digest of the file
   */
  private Future<Digest> tryUrl(int index) {
    if (stopped) {
      return Future.failedFuture(new CancellationException());
    }
    if (index == remainingUrls.size()) {
      return startNextRound();
    }
    SourceUrl url = remainingUrls.get(index);
    return (checksum == null
        ? Future.succeededFuture(0L)
        : vertx.fileSystem().props(file.toString()).map(FileProps::size).otherwise(0L))
        .compose(offset -> {
          transfer = new HttpTransfer(vertx, client, proxy, url, login, file, offset);
          reportedBytes = offset;
          downloads.addAttempt(id, url.toString(), offset);
          return transfer.run()
              .andThen(_ -> reportProgress())
              .compose(_ -> vertx.executeBlocking(() -> new FileTree(file).computeDigest(), false))
              .compose(digest -> checksum == null || digest.equals(checksum)
                  ? Future.succeededFuture(digest)
                  : vertx.fileSystem().delete(file.toString()).<Digest> compose(_ -> Future.failedFuture(
                      new TransferException(url, offset > 0, "has digest '" + digest + "', not its checksum '"
                          + checksum + "'.", null))))
              .onFailure(_ -> hasGrownThisRound |= checksum != null && transfer.receivedBytes() > offset);
        })
        .recover(failure -> {
          if (stopped) {
            return Future.failedFuture(failure);
          }
          lastError = failure.getMessage();
          downloads.setError(id, lastError);
          if (failure instanceof TransferException transferFailure && transferFailure.isRetryable()) {
            return tryUrl(index + 1);
          }
          remainingUrls.remove(index);
          return tryUrl(index);
        });
  }

  /**
   * Ends a round in which every URL failed: waits before the next round, or gives up.
   */
  private Future<Digest> startNextRound() {
    failedRounds = hasGrownThisRound ? 0 : failedRounds + 1;
    hasGrownThisRound = false;
    if (remainingUrls.isEmpty() || failedRounds == MAX_FAILED_ROUNDS) {
      return Future.failedFuture(new IllegalStateException(lastError));
    }
    downloads.transition(id, DownloadTransition.WAIT_TO_RETRY);
    Promise<Void> waited = Promise.promise();
    nextRound = waited;
    long timer = vertx.setTimer(FIRST_DELAY.toMillis() << Math.max(failedRounds - 1, 0), _ -> waited.tryComplete());
    return waited.future()
        .onFailure(_ -> vertx.cancelTimer(timer))
        .compose(_ -> {
          downloads.transition(id, DownloadTransition.RETRY);
          return tryUrl(0);
        });
  }

  private void reportProgress() {
    HttpTransfer current = transfer;
    if (current != null && current.receivedBytes() != reportedBytes) {
      reportedBytes = current.receivedBytes();
      downloads.setProgress(id, reportedBytes, current.totalBytes());
    }
  }
}
