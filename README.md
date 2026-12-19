# Cloudeko Artifacts

A store of files kept by their digest, and the downloads that fill it, over gRPC on a Unix domain socket. A program
gives the service a source, URLs of a file with its checksum or a path on the machine, and gets back the digest and
the folder of its files: downloaded once, from the first mirror that has them, resumed after a cut or a restart,
checked, unpacked when they are an archive, and read-only. A reference keeps the files while a program needs them.
URLs without a checksum resolve to a digest: the service trusts the file it receives on first use, and reports its
SHA-256, which the program can give as the checksum from then on.

## Get started

Start the service with its data folder and the path of its socket:

```sh
cloudeko-artifacts /var/lib/cloudeko/artifacts /var/lib/cloudeko/artifacts/artifacts.sock
```

The service keeps its artifacts in `/var/lib/cloudeko/artifacts/sha256/`, and serves
`cloudeko.artifacts.v1.ArtifactService` on the socket:

| Call              | What it does                                                         |
| ----------------- | -------------------------------------------------------------------- |
| `GetStatus`       | Returns the version, what the store holds, and the downloads         |
| `StartDownload`   | Starts a download of a source, or joins the one of the same checksum |
| `GetDownload`     | Returns a download                                                   |
| `ListDownloads`   | Lists every download                                                 |
| `WatchDownloads`  | Sends the downloads as they are, then each change                    |
| `CancelDownload`  | Stops a download, and deletes what it received                       |
| `GetArtifact`     | Returns the folder and the record of a digest                        |
| `ListArtifacts`   | Lists every artifact                                                 |
| `VerifyArtifact`  | Hashes the files of an artifact again                                |
| `SetReference`    | Points a name at an artifact                                         |
| `ListReferences`  | Lists the references whose name starts with a prefix                 |
| `DeleteReference` | Deletes a reference                                                  |
| `Prune`           | Deletes every artifact that no reference points at                   |

Each release has the native binary for Linux on x64 and arm64 and Windows on x64, in an archive with the binary at
its top level: `cloudeko-artifacts-linux-x64.tar.gz`, `cloudeko-artifacts-linux-arm64.tar.gz` and `cloudeko-artifacts-windows-x64.zip`.

## Modules

| Module                   | What it has                                                                              |
| ------------------------ | ---------------------------------------------------------------------------------------- |
| `cloudeko-artifacts-api` | The protocol in [proto/](proto/), its Java messages and Vert.x gRPC stubs, and `Digest`  |
| `cloudeko-artifacts`     | The service and its native binary                                                        |

## Documentation

- Concept: [Artifacts and references](docs/concepts/artifacts-and-references.md)
- Concept: [Downloads](docs/concepts/downloads.md)
- How to: [Call the service from Java](docs/how-to/call-the-service-from-java.md)
- How to: [Build the native image](docs/how-to/build-the-native-image.md)
- Reference: [Artifact service](docs/reference/artifact-service.md)
- Reference: [Command](docs/reference/command.md)

## Run the tests

Java 25 and Maven 3.9 or later:

```sh
mvn verify
```

## License

[Apache License 2.0](LICENSE)
