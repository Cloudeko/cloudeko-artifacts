package dev.cloudeko.artifacts.store.internal;

import dev.cloudeko.artifacts.api.Digest;
import java.nio.file.Path;

/**
 * An artifact ready to enter an {@link ArtifactStore}: a folder with its files in {@code files/}, which a download
 * received and checked.
 *
 * @param folder the staged folder, which the store moves in, or deletes when it has the digest
 * @param digest the digest of the files as they came: the checksum of a file, its SHA-256 when it has none, or the
 * digest of a path
 * @param source the URL or path the files came from
 */
public record StagedArtifact(Path folder, Digest digest, String source) {
}
