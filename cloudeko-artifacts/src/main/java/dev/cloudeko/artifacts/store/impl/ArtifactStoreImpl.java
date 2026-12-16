package dev.cloudeko.artifacts.store.impl;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.PruneResponse;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactResponse;
import dev.cloudeko.artifacts.file.FileTree;
import dev.cloudeko.artifacts.store.internal.ArtifactStore;
import dev.cloudeko.artifacts.store.internal.ReferenceName;
import dev.cloudeko.artifacts.store.internal.StagedArtifact;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.grpc.common.GrpcStatus;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The {@link ArtifactStore} over the {@link ArtifactFolder} of each artifact in {@code sha256/}, and a
 * {@link ReferenceFile}.
 */
public final class ArtifactStoreImpl implements ArtifactStore {

  private static final String HEX_PATTERN = "[0-9a-f]{64}";

  private final Vertx vertx;
  private final Path sha256Folder;
  private final ReferenceFile references;
  private final Map<Digest, Artifact> artifactByDigest = new HashMap<>();

  public ArtifactStoreImpl(Vertx vertx, Path folder) {
    this.vertx = vertx;
    this.sha256Folder = folder.resolve("sha256");
    this.references = new ReferenceFile(vertx.fileSystem(), folder.resolve("references"));
  }

  @Override
  public Future<Void> load() {
    return vertx.fileSystem().mkdirs(sha256Folder.toString())
        .compose(_ -> vertx.fileSystem().readDir(sha256Folder.toString(), HEX_PATTERN))
        .compose(folders -> Future.all(folders.stream().map(folder -> new ArtifactFolder(vertx, Path.of(folder))
            .read()
            .onSuccess(found -> found.ifPresent(artifact -> artifactByDigest.put(new Digest(artifact.getDigest()),
                artifact))))
            .toList()))
        .compose(_ -> references.load());
  }

  @Override
  public boolean has(Digest digest) {
    return artifactByDigest.containsKey(digest);
  }

  @Override
  public Future<Artifact> get(Digest digest) {
    Artifact artifact = artifactByDigest.get(digest);
    return artifact == null
        ? Future.failedFuture(new StatusException(GrpcStatus.NOT_FOUND, "Artifact '" + digest
            + "' is not in the store."))
        : Future.succeededFuture(artifact);
  }

  @Override
  public List<Artifact> list() {
    return List.copyOf(artifactByDigest.values());
  }

  @Override
  public long countBytes() {
    return artifactByDigest.values().stream().mapToLong(Artifact::getSizeBytes).sum();
  }

  @Override
  public Future<VerifyArtifactResponse> verify(Digest digest) {
    return get(digest).compose(artifact -> new ArtifactFolder(vertx, sha256Folder.resolve(digest.getHex())).verify(artifact));
  }

  @Override
  public Future<Artifact> add(StagedArtifact staged, Supplier<List<ReferenceName>> referenceNames) {
    Digest digest = staged.digest();
    ArtifactFolder folder = new ArtifactFolder(vertx, sha256Folder.resolve(digest.getHex()));
    return folder.withLock(() -> {
      Artifact existing = artifactByDigest.get(digest);
      return (existing == null
          ? folder.moveIn(staged, Instant.now())
          : vertx.executeBlocking(() -> {
            new FileTree(staged.folder()).delete();
            return existing;
          }, false))
          .compose(artifact -> {
            artifactByDigest.put(digest, artifact);
            return Future.all(referenceNames.get().stream().map(name -> references.set(name, digest)).toList())
                .map(artifact);
          });
    });
  }

  @Override
  public Future<Reference> setReference(ReferenceName name, Digest digest) {
    return new ArtifactFolder(vertx, sha256Folder.resolve(digest.getHex()))
        .withLock(() -> get(digest).compose(_ -> references.set(name, digest)))
        .map(Reference.newBuilder().setName(name.text()).setDigest(digest.text()).build());
  }

  @Override
  public Future<Void> deleteReference(ReferenceName name) {
    return references.delete(name);
  }

  @Override
  public List<Reference> listReferences(String prefix) {
    return references.list(prefix);
  }

  @Override
  public Future<PruneResponse> prune() {
    PruneResponse.Builder pruned = PruneResponse.newBuilder();
    return vertx.fileSystem().readDir(sha256Folder.toString(), HEX_PATTERN)
        .map(folders -> Stream.concat(artifactByDigest.keySet().stream(), folders.stream()
            .map(folder -> new Digest("sha256:" + Path.of(folder).getFileName())))
            .collect(Collectors.toSet()))
        .compose(digests -> Future.all(digests.stream().map(digest -> {
          ArtifactFolder folder = new ArtifactFolder(vertx, sha256Folder.resolve(digest.getHex()));
          return folder.withLock(() -> {
            if (references.contains(digest)) {
              return Future.succeededFuture();
            }
            Artifact artifact = artifactByDigest.remove(digest);
            return folder.delete().onSuccess(_ -> pruned.addDeleted(digest.text())
                .setFreedBytes(pruned.getFreedBytes() + (artifact == null ? 0 : artifact.getSizeBytes())));
          });
        }).toList()))
        .map(_ -> pruned.build());
  }
}
