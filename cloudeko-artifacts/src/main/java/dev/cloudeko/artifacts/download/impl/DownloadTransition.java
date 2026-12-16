package dev.cloudeko.artifacts.download.impl;

import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_CANCELLED;
import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_FAILED;
import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_QUEUED;
import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_RUNNING;
import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_SUCCEEDED;
import static dev.cloudeko.artifacts.api.v1.DownloadState.DOWNLOAD_STATE_WAITING;

import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.DownloadState;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * A move of a download from one state to another, the only way its state changes. A new download starts
 * {@code QUEUED}, or {@code SUCCEEDED} when the store has its artifact already.
 */
enum DownloadTransition implements UnaryOperator<Download.Builder> {

  /**
   * A worker takes the download.
   */
  RUN(DOWNLOAD_STATE_RUNNING, DOWNLOAD_STATE_QUEUED),

  /**
   * Every URL failed in a round, and the download waits for the next.
   */
  WAIT_TO_RETRY(DOWNLOAD_STATE_WAITING, DOWNLOAD_STATE_RUNNING),

  /**
   * The wait is over, and the next round starts.
   */
  RETRY(DOWNLOAD_STATE_RUNNING, DOWNLOAD_STATE_WAITING),

  /**
   * The artifact is in the store.
   */
  SUCCEED(DOWNLOAD_STATE_SUCCEEDED, DOWNLOAD_STATE_RUNNING),

  /**
   * The download gave up, or a restart lost the login of its source.
   */
  FAIL(DOWNLOAD_STATE_FAILED, DOWNLOAD_STATE_QUEUED, DOWNLOAD_STATE_RUNNING, DOWNLOAD_STATE_WAITING),

  /**
   * {@code CancelDownload} stopped it.
   */
  CANCEL(DOWNLOAD_STATE_CANCELLED, DOWNLOAD_STATE_QUEUED, DOWNLOAD_STATE_RUNNING, DOWNLOAD_STATE_WAITING),

  /**
   * The service restarted, and the download goes on from what its work folder has.
   */
  REQUEUE(DOWNLOAD_STATE_QUEUED, DOWNLOAD_STATE_QUEUED, DOWNLOAD_STATE_RUNNING, DOWNLOAD_STATE_WAITING);

  private final DownloadState to;
  private final Set<DownloadState> from;

  DownloadTransition(DownloadState to, DownloadState... from) {
    this.to = to;
    this.from = Set.of(from);
  }

  /**
   * @param download the download
   * @return the download in the state it moves to
   * @throws IllegalStateException when the download is not in a state it moves from
   */
  @Override
  public Download.Builder apply(Download.Builder download) {
    if (!from.contains(download.getState())) {
      throw new IllegalStateException("Download '" + download.getId() + "' cannot " + name() + " from "
          + download.getState() + ".");
    }
    return download.setState(to);
  }
}
