package dev.cloudeko.artifacts.store.internal;

import dev.cloudeko.artifacts.api.Digest;
import dev.cloudeko.artifacts.api.v1.Artifact;
import dev.cloudeko.artifacts.api.v1.PruneResponse;
import dev.cloudeko.artifacts.api.v1.Reference;
import dev.cloudeko.artifacts.api.v1.VerifyArtifactResponse;
import dev.cloudeko.artifacts.store.impl.ArtifactStoreImpl;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.grpc.server.StatusException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * The artifacts of the service, each kept by its {@link Digest}, and the references that keep them. An artifact is
 * the folder {@code sha256/<hex>/} of the store: its read-only files in {@code files/}, and its record, the
 * {@link Artifact} message, in {@code artifact.pb}. A reference is a name that points at one digest, kept in the file
 * {@code references}.
 *
 * <h2><a id="entries">Entries</a></h2>
 *
 * <p>
 * An artifact is whole or absent. {@link #add} takes a staged folder, writes the record into it, and moves it into
 * {@code sha256/} in one move. Nothing writes the files of an artifact once they are in place. The store reads every
 * record when it loads, and answers from memory after that.
 *
 * <h2><a id="references">References</a></h2>
 *
 * <p>
 * The store never decides on its own what to delete. {@link #prune} deletes every artifact that no reference names,
 * and nothing else.
 *
 * <h2><a id="threads">Threads</a></h2>
 *
 * <p>
 * It is used on one Vert.x context only. An add, a reference set on a digest and a prune of it each hold the Vert.x
 * local lock of the folder of the digest while they run, so each starts once the one before it has completed, and a
 * prune never deletes an artifact that an add or a reference keeps. Hashing, moving and deleting run on worker
 * threads, never on an event loop.
 */
public interface ArtifactStore {

  /**
   * Creates the store of a folder.
   *
   * @param vertx the Vert.x instance
   * @param folder the folder of the store, created when it is missing
   * @return the store, not loaded yet
   */
  static ArtifactStore create(Vertx vertx, Path folder) {
    return new ArtifactStoreImpl(vertx, folder);
  }

  /**
   * Reads the record of every artifact, and the references. A folder without a readable record is left out, and
   * {@link #prune} deletes it.
   *
   * @return done, or a failure when a folder or the references cannot be read
   */
  Future<Void> load();

  /**
   * @return whether the store has the artifact of a digest
   */
  boolean has(Digest digest);

  /**
   * @return the artifact, or a {@code NOT_FOUND} {@link StatusException} when the store does not have it
   */
  Future<Artifact> get(Digest digest);

  /**
   * @return every artifact
   */
  List<Artifact> list();

  /**
   * @return the bytes of the files of every artifact
   */
  long countBytes();

  /**
   * Hashes the files of an artifact again, and compares them with its record. A file that is missing makes it not
   * intact.
   *
   * @return the response, or a {@code NOT_FOUND} {@link StatusException} when the store does not have the artifact
   */
  Future<VerifyArtifactResponse> verify(Digest digest);

  /**
   * Adds a staged artifact while it holds the lock of its digest, then points references at it. When the store has the digest, it
   * deletes the staged folder and keeps the artifact it has.
   *
   * @param staged the staged artifact, whose files the store makes read-only
   * @param referenceNames the names of the references, read once the artifact is in the store
   * @return the artifact, or a failure when the files cannot be moved in
   */
  Future<Artifact> add(StagedArtifact staged, Supplier<List<ReferenceName>> referenceNames);

  /**
   * Points a reference at an artifact, and replaces where it pointed before.
   *
   * @return the reference, or a {@code NOT_FOUND} {@link StatusException} when the store does not have the artifact
   */
  Future<Reference> setReference(ReferenceName name, Digest digest);

  /**
   * Deletes a reference, and does nothing when it does not exist.
   *
   * @return done once the references are written
   */
  Future<Void> deleteReference(ReferenceName name);

  /**
   * @param prefix the start of the names, or empty for every reference
   * @return the references whose name starts with the prefix, sorted by name
   */
  List<Reference> listReferences(String prefix);

  /**
   * Deletes, each while it holds the lock of its digest, every artifact that no reference names, and every folder in
   * {@code sha256/} without a record.
   *
   * @return the digests deleted and the bytes freed
   */
  Future<PruneResponse> prune();
}
