package dev.cloudeko.artifacts.download.impl;

import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
import dev.cloudeko.artifacts.archive.internal.Archive;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.StagedArtifact;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.ext.auth.authentication.UsernamePasswordCredentials;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Where the files of a download come from. A source is made from the request that starts its download, or from the
 * record of its download when the service restarts. It fetches its files into the work folder of its download,
 * checks them against their digest, and stages them in {@code artifact/files/} of the work folder: a received
 * folder as it is, the content of a received archive, or any other received file as the only file.
 *
 * <p>
 * A source tells the {@link DownloadStore} what it does: its transfers, its waits, its last error and the bytes
 * received. It is used on the Vert.x context
 * of its {@link DownloadQueueImpl} only.
 */
abstract sealed class Source permits HttpSource, PathSource {

  final Vertx vertx;

  Source(Vertx vertx) {
    this.vertx = vertx;
  }

  /**
   * Creates the source of a request.
   *
   * @return the source
   * @throws IllegalArgumentException naming what is wrong when the request has no source, or its source is not one
   */
  static Source create(StartDownloadRequest request, Vertx vertx, DownloadProxy proxy) {
    return switch (request.getSourceCase()) {
      case HTTP -> new HttpSource(vertx, proxy, request.getHttp().getUrlsList(), request.getHttp().hasChecksum()
          ? request.getHttp().getChecksum()
          : null,
          request.getHttp().hasLogin()
              ? new UsernamePasswordCredentials(request.getHttp().getLogin().getUsername(), request.getHttp()
                  .getLogin().getPassword())
              : null);
      case PATH -> new PathSource(vertx, request.getPath().getPath());
      case SOURCE_NOT_SET -> throw new IllegalArgumentException("The request has no source: neither 'http' nor "
          + "'path'.");
    };
  }

  /**
   * Creates the source of a download that had not finished when the service stopped. The record of a download has no
   * login.
   *
   * @return the source
   */
  static Source create(Download download, Vertx vertx, DownloadProxy proxy) {
    return download.getPath().isEmpty()
        ? new HttpSource(vertx, proxy, download.getUrlsList(), download.hasChecksum() ? download.getChecksum() : null,
            null)
        : new PathSource(vertx, download.getPath());
  }

  /**
   * Writes the source into the record of its download, without its login.
   *
   * @param download the download
   * @return the download
   */
  abstract Download.Builder copyTo(Download.Builder download);

  /**
   * Fetches the files and stages them, going on from what the work folder has.
   *
   * @param workFolder the work folder of the download
   * @param downloads the store that it tells what it does
   * @param id the download
   * @return the staged artifact, or a failure naming what went wrong
   */
  abstract Future<StagedArtifact> fetch(Path workFolder, DownloadStore downloads, String id);

  /**
   * Stops receiving, and keeps what was received. The future of {@link #fetch} fails then.
   */
  abstract void stop();

  /**
   * Stages a received file in {@code artifact/files/} of the work folder, in place of what an earlier attempt
   * staged: the content of an archive, or the file as the only file.
   *
   * @param file the received file, in the work folder
   * @param workFolder the work folder
   * @return the staged folder {@code artifact/}, or a failure naming the entry of an archive that cannot be unpacked
   */
  final Future<Path> stageFile(Path file, Path workFolder) {
    Path staged = workFolder.resolve("artifact");
    return vertx.executeBlocking(() -> {
      new FileTree(staged).delete();
      Path files = Files.createDirectories(staged.resolve("files"));
      Optional<Archive> archive = Archive.create(file);
      if (archive.isPresent()) {
        archive.get().unpack(files);
      } else {
        Files.move(file, files.resolve(file.getFileName()));
      }
      return staged;
    }, false);
  }
}
