# Artifacts and references

An artifact is a set of files that the service keeps by its digest. A program starts a download of a source, and reads
the files where the service keeps them. Many programs that ask for the same source share one copy, downloaded once.
A reference is a name that keeps an artifact. `Prune` deletes the artifacts that no reference keeps.

## The digest

A digest is `sha256:` and 64 lowercase hex digits. The digest of an `http` source is its `checksum`: the SHA-256 of
the downloaded file, before it is unpacked. The service sends no request when it has the artifact of that digest, and
keeps a download only when its SHA-256 is the checksum.

An `http` source without a `checksum` is trusted on first use. The service receives the file at every download, and
its SHA-256 is the digest: the download reports it in `digest` once it succeeds, and the artifact is stored under it.
A file that changed at its URL is a new artifact. A program that keeps the digest and gives it as the `checksum` from
then on gets the artifact the store has at once, or a download that fails when the file at the URL is another one.

A `path` source has no checksum. The service computes its digest at every download, so a file that was built again is
a new artifact:

- The digest of a file is the SHA-256 of its bytes.
- The digest of a folder is the SHA-256 of one line for each file in it, sorted by path: the path below the folder
  with `/` between its parts, a zero byte, the hex SHA-256 of the file, and a newline.

The service hashes the copy again. A file that changed while the service copied it fails the download, so it never
enters the store under the digest it had before.

## What an artifact has

| Source                                                      | The files of the artifact                     |
| ----------------------------------------------------------- | --------------------------------------------- |
| A file whose name ends with `.tar.gz`, `.tgz`, `.tar.xz`, `.txz` or `.zip` | What the archive has            |
| Any other file, such as a `.jar`                            | The file, as the only file of its folder      |
| A folder, for a `path` source                               | A copy of the folder                          |

The end of the name is compared without regard to case. An entry of an archive must stay in its folder: an entry
whose path leaves it, a symbolic link whose target leaves it, an entry below a symbolic link, a hard link to a
symbolic link, or a device fails the download.

Besides its files, an artifact has its size in bytes, the URL or path it came from, the time it was stored, and its
content digest: the digest of its folder of files, computed as for a `path` source. For a folder source, the content
digest is the digest. For a file, they differ, as the digest is of the file and the content digest is of what the
service made of it.

## Read-only and whole

The files of an artifact are read-only: a folder and an executable file get `r-xr-xr-x`, any other file `r--r--r--`.
A program reads them where they are, and never writes them. `VerifyArtifact` hashes them again and compares the result
with the content digest, so a program can find a file that something changed anyway.

The service prepares an artifact in `tmp/`, writes its record beside its files, and moves the whole folder into
`sha256/<HEX>/` in one move. A download that fails leaves nothing in `sha256/`. A folder in `sha256/` without a record,
such as one that a disk error left, is not an artifact: no call returns it, and `Prune` deletes it.

## References

A reference is a name of 1 to 253 letters, digits, `.`, `_`, `-` and `/`, starting with a letter or a digit, that
points at one artifact. A name such as `weather/1.4.0` is one way to use them, and the service gives `/` no meaning
of its own beyond letting `ListReferences` filter by a prefix such as `weather/`.

A download sets the references of its request once its artifact is in the store. `SetReference` points a name at an
artifact that the store has, in place of where it pointed before. `DeleteReference` deletes a name, and does nothing
when it does not exist.

## Prune

`Prune` deletes every artifact that no reference points at, and every folder in `sha256/` that is not a whole
artifact. It returns the digests it deleted and the bytes it freed. The service never deletes an artifact on its own.

A program that keeps artifacts sets a reference for each, and deletes the reference when it no longer needs the
artifact. Any program can then call `Prune`.

## One call on a digest at a time

The calls on one digest run one at a time: each starts once the one before it has completed. An artifact that a download is
adding, or that `SetReference` points a reference at, waits for a prune of the same digest, and a prune waits for
them. So a prune never deletes an artifact that a reference was set on before the prune reached it. Calls on
different digests run at the same time.
