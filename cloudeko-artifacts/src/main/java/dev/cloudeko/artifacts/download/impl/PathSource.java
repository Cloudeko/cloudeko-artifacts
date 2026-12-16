package dev.cloudeko.artifacts.download.impl;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Download;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.StagedArtifact;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A file or folder on the machine of the service. It has no checksum: its digest is computed at every download, so a
 * rebuilt file is a new artifact. The copy is hashed again, and a copy whose digest is not the one computed before
 * fails, so a file rebuilt during the copy never enters the store under the old digest. A copy starts over after a
 * restart, and cannot be stopped halfway.
 */
final class PathSource extends Source {

  private final Path path;

  PathSource(Vertx vertx, String path) {
    super(vertx);
    this.path = Path.of(path);
    if (!this.path.isAbsolute() || this.path.getFileName() == null) {
      throw new IllegalArgumentException("Path '" + path + "' of the source is not an absolute path that names a "
          + "file or folder.");
    }
  }

  @Override
  Download.Builder copyTo(Download.Builder download) {
    return download.setPath(path.toString());
  }

  @Override
  Future<StagedArtifact> fetch(Path workFolder, DownloadStore downloads, String id) {
    return vertx.fileSystem().props(path.toString())
        .recover(failure -> Future.failedFuture(new IllegalStateException("Path '" + path
            + "' of the source cannot be read.", failure)))
        .compose(props -> {
          Path copy = props.isDirectory()
              ? workFolder.resolve("artifact").resolve("files")
              : workFolder.resolve("download").resolve(path.getFileName().toString());
          return vertx.executeBlocking(() -> {
            new FileTree(workFolder).delete();
            Files.createDirectories(copy.getParent());
            Digest digest = new FileTree(path).computeDigest();
            vertx.fileSystem().copyRecursiveBlocking(path.toString(), copy.toString(), true);
            Digest copied = new FileTree(copy).computeDigest();
            if (!copied.equals(digest)) {
              throw new IllegalStateException("Path '" + path + "' of the source changed from '" + digest + "' to '"
                  + copied + "' while it was copied.");
            }
            return digest;
          }, false).compose(digest -> (props.isDirectory()
              ? Future.succeededFuture(copy.getParent())
              : stageFile(copy, workFolder))
              .map(staged -> new StagedArtifact(staged, digest, path.toString())));
        });
  }

  @Override
  void stop() {
  }
}
