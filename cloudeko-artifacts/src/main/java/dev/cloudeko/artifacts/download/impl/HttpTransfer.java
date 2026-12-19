package dev.cloudeko.artifacts.download.impl;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.file.AsyncFile;
import io.vertx.core.file.OpenOptions;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.RequestOptions;
import io.vertx.ext.auth.authentication.UsernamePasswordCredentials;
import java.nio.file.Path;
import java.time.Duration;
import java.util.OptionalLong;
import java.util.Set;

/**
 * One transfer of a file from one URL. It follows up to 10 redirects, and a redirect to another scheme, host or port
 * drops its login. When the file has bytes already, it asks for the rest with a {@code Range} request, and
 * starts over when the server answers with the whole file. A request fails after 60 s without a byte. It fails with an {@link TransferException} that names the URL, retryable for a connection that
 * fails
 * or drops, and for an HTTP status of 408, 429 or 5xx. After it ends, the file ends where its last byte was written.
 */
final class HttpTransfer {

  private static final String RANGE = "Range";
  private static final int MAX_REDIRECTS = 10;
  private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);
  private static final Set<Integer> RETRYABLE_STATUSES = Set.of(408, 429);
  private static final Duration IDLE_TIMEOUT = Duration.ofSeconds(60);

  private final Vertx vertx;
  private final HttpClient client;
  private final DownloadProxy proxy;
  private final SourceUrl url;
  private final UsernamePasswordCredentials login;
  private final Path file;
  private final long offset;
  private AsyncFile output;
  private OptionalLong totalBytes = OptionalLong.empty();

  HttpTransfer(Vertx vertx, HttpClient client, DownloadProxy proxy, SourceUrl url, UsernamePasswordCredentials login,
      Path file, long offset) {
    this.vertx = vertx;
    this.client = client;
    this.proxy = proxy;
    this.url = url;
    this.login = login;
    this.file = file;
    this.offset = offset;
  }

  /**
   * Receives the file, or its rest.
   *
   * @return done once the server has sent the file, or an {@link TransferException}
   */
  Future<Void> run() {
    return vertx.fileSystem().open(file.toString(), new OpenOptions().setWrite(true).setCreate(true))
        .compose(opened -> {
          output = opened.setWritePos(offset);
          return get()
              .eventually(opened::close)
              .eventually(() -> vertx.fileSystem().truncate(file.toString(), opened.getWritePos()));
        });
  }

  /**
   * @return the URL it transfers from
   */
  SourceUrl url() {
    return url;
  }

  /**
   * @return the bytes the file has now
   */
  long receivedBytes() {
    return output == null ? offset : output.getWritePos();
  }

  /**
   * @return the length of the file, when the server sent it
   */
  OptionalLong totalBytes() {
    return totalBytes;
  }

  private Future<Void> get() {
    RequestOptions request = new RequestOptions().setMethod(HttpMethod.GET).setAbsoluteURI(url.toString())
        .setFollowRedirects(true).setIdleTimeout(IDLE_TIMEOUT.toMillis());
    proxy.find(url.uri()).ifPresent(request::setProxyOptions);
    if (login != null) {
      request.putHeader(HttpHeaders.AUTHORIZATION, login.toHttpAuthorization());
    }
    if (offset > 0) {
      request.putHeader(RANGE, "bytes=" + offset + "-");
    }
    return client.request(request).compose(sent -> sent.setMaxRedirects(MAX_REDIRECTS).send())
        .recover(failure -> Future.failedFuture(new TransferException(url, true, "failed: " + failure.getMessage(),
            failure)))
        .compose(response -> {
          int status = response.statusCode();
          String range = response.getHeader(HttpHeaders.CONTENT_RANGE);
          if (status == 206 && offset > 0 && range != null && range.startsWith("bytes " + offset + "-")) {
            return write(response, offset, range.substring(range.indexOf('/') + 1));
          }
          if (status == 200) {
            return write(response, 0, response.getHeader(HttpHeaders.CONTENT_LENGTH));
          }
          if (status == 416 && offset > 0) {
            return response.end();
          }
          String problem = REDIRECT_STATUSES.contains(status) && response.getHeader(HttpHeaders.LOCATION) != null
              ? "was redirected more than " + MAX_REDIRECTS + " times."
              : "failed with HTTP status " + status + ".";
          boolean retryable = RETRYABLE_STATUSES.contains(status) || status >= 500;
          return response.end().compose(_ -> Future.failedFuture(new TransferException(url, retryable, problem, null)));
        });
  }

  private Future<Void> write(HttpClientResponse response, long position, String length) {
    if (length != null && length.matches("\\d{1,18}")) {
      totalBytes = OptionalLong.of(Long.parseLong(length));
    }
    output.setWritePos(position);
    return response.pipe().endOnComplete(false).endOnFailure(false).to(output)
        .recover(failure -> Future.failedFuture(new TransferException(url, true, "failed: " + failure.getMessage(),
            failure)));
  }

}
