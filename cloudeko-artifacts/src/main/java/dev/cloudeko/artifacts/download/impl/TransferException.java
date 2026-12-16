package dev.cloudeko.artifacts.download.impl;

/**
 * Why a transfer of a download from one URL failed, with a message that names the URL. A retryable failure, such as a
 * connection that dropped or an HTTP status of 5xx, may pass when the URL is tried again. Any other failure, such as an
 * HTTP status of 404, takes the URL out of the download.
 */
final class TransferException extends Exception {

  private final boolean retryable;

  TransferException(SourceUrl url, boolean retryable, String problem, Throwable cause) {
    super("Download of '" + url + "' " + problem, cause);
    this.retryable = retryable;
  }

  boolean isRetryable() {
    return retryable;
  }
}
