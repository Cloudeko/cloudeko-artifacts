# Artifact service

The service serves the gRPC service `cloudeko.artifacts.v1.ArtifactService`, defined in
[service.proto](../../proto/cloudeko/artifacts/v1/service.proto). Any program that can connect to the socket can call
it. The service opens its socket only once it is ready, so when `GetStatus` returns, the service is ready.

## Calls

| Call              | Request fields                   | Response                    | What it does                                                      |
| ----------------- | -------------------------------- | --------------------------- | ----------------------------------------------------------------- |
| `GetStatus`       | None                             | `GetStatusResponse`         | Returns the version, what the store holds, and the downloads      |
| `StartDownload`   | `http` or `path`, `references`   | `Download`                  | Starts a download, or joins the download of the same checksum     |
| `GetDownload`     | `id`                             | `Download`                  | Returns a download                                                |
| `ListDownloads`   | None                             | `downloads`                 | Lists every download, oldest first                                |
| `WatchDownloads`  | `ids`, or none for every download | A stream of `Download`     | Sends the downloads as they are, then each change                 |
| `CancelDownload`  | `id`                             | `Download`                  | Stops a download, and deletes what it received                    |
| `GetArtifact`     | `digest`                         | `Artifact`                  | Returns the artifact of a digest                                  |
| `ListArtifacts`   | None                             | `artifacts`                 | Lists every artifact                                              |
| `VerifyArtifact`  | `digest`                         | `intact`, `content_digest`  | Hashes the files of an artifact again                             |
| `SetReference`    | `name`, `digest`                 | `Reference`                 | Points a reference at an artifact the store has                   |
| `ListReferences`  | `prefix`, or none for every one  | `references`                | Lists the references whose name starts with the prefix, by name   |
| `DeleteReference` | `name`                           | None                        | Deletes a reference, and does nothing when it does not exist      |
| `Prune`           | None                             | `deleted`, `freed_bytes`    | Deletes every artifact that no reference points at                |

[Artifacts and references](../concepts/artifacts-and-references.md) and [Downloads](../concepts/downloads.md) say
how they behave.

## Sources

| Source | Fields                                                                                  |
| ------ | --------------------------------------------------------------------------------------- |
| `http` | `urls`, one or more `http` or `https` URLs of the same file, each ending with the name of a file. `checksum`, the digest of the file, or none for the service to take the SHA-256 of the file it receives. `login`, a `username` and `password`, when the servers need one |
| `path` | `path`, the absolute path of a file or folder on the machine of the service             |

Without a `checksum`, the download receives the file every time it runs, joins no other download, and starts the file
over at each attempt. Once it succeeds, its `digest` is the SHA-256 of the file, and `GetArtifact` returns the
artifact of that digest. A `checksum` that is set must be a digest: an empty one fails.

The service sends the `login` with HTTP basic authentication, and only to the scheme, host and port of each URL,
never to another of a redirect. It keeps it in memory until the download finishes, and never logs, stores or returns
it. A `Download` says only `has_login`. A URL with a login in it fails, so a login is never in an error that names the
URL.

The service downloads through the proxy that its environment names:

| Variable      | What it is                                                                          |
| ------------- | ----------------------------------------------------------------------------------- |
| `HTTP_PROXY`  | The proxy of an `http` URL                                                          |
| `HTTPS_PROXY` | The proxy of an `https` URL, which the proxy tunnels with `CONNECT`                 |
| `NO_PROXY`    | Host names separated by commas. Each matches the host and every host below it. `*` matches every host |

Each variable is read in upper case, then in lower case. A proxy is an `http` URL, or a host and port without a
scheme. A user and password in it log in to the proxy.

## Messages

| Message    | Fields                                                                                                     |
| ---------- | ---------------------------------------------------------------------------------------------------------- |
| `Download` | `id`, `state`, the source as `urls`, `checksum` when it has one and `has_login`, or `path`, `references`, `received_bytes`, `total_bytes` when the server sent the length, `attempts`, `url` of the last attempt, `error`, `digest` once it succeeded, the checksum or the SHA-256 of the file without one, `created_at`, `updated_at` |
| `Artifact` | `digest`, `folder`, the absolute path of its read-only files, `size_bytes`, `content_digest`, `source`, the URL or path it came from, `created_at` |
| `Reference` | `name`, `digest`                                                                                          |
| `GetStatusResponse` | `version`, `artifact_count`, `artifact_bytes`, `free_bytes` of the file system of the data folder, `queued_downloads`, `running_downloads` |

## Errors of a call

`<URL>`, `<PATH>`, `<DIGEST>`, `<NAME>` and `<ID>` are the values of the request. `<REASON>` is the error of the
operating system or the parser.

| Call                             | Status                | Message                                                                 | When                                             |
| -------------------------------- | --------------------- | ----------------------------------------------------------------------- | ------------------------------------------------ |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `The request has no source: neither 'http' nor 'path'.`                 | The request has no source                        |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `The source has no URL.`                                                | `urls` is empty                                  |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `URL '<URL>' does not end with the name of a file.`                     | A URL ends with `/`, `.` or `..`                 |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `URL '<URL>' is not an http or https URL with a host.`                  | A URL has another scheme, or no host             |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `A URL of the source has a login in it, which belongs in 'login'.`      | A URL has a user, such as `https://user:password@host/file` |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `A URL of the source is not a URL: <REASON> at index <N>.`              | A URL cannot be parsed                           |
| `StartDownload`                  | `INVALID_ARGUMENT`    | `Path '<PATH>' of the source is not an absolute path that names a file or folder.` | The path is relative, or is `/`       |
| `StartDownload`, `SetReference`, `DeleteReference` | `INVALID_ARGUMENT` | `Reference '<NAME>' is not 1 to 253 letters, digits, '.', '_', '-' and '/', starting with a letter or a digit.` | A name has another form |
| `StartDownload`, `GetArtifact`, `VerifyArtifact`, `SetReference` | `INVALID_ARGUMENT` | `Digest '<DIGEST>' is not 'sha256:' and 64 lowercase hex digits.` | The checksum or digest has another form, uppercase hex included, or is empty |
| `GetDownload`, `WatchDownloads`, `CancelDownload` | `NOT_FOUND` | `Download '<ID>' does not exist.`                              | The ID never existed, or its download finished more than 24 hours ago |
| `CancelDownload`                 | `FAILED_PRECONDITION` | `Download '<ID>' has finished.`                                         | The download succeeded, failed or was cancelled  |
| `GetArtifact`, `VerifyArtifact`, `SetReference` | `NOT_FOUND` | `Artifact '<DIGEST>' is not in the store.`                     | The store does not have the artifact             |
| Any                              | `INTERNAL`            | `<REASON>`                                                              | The data folder cannot be read or written        |

An error never contains a password.

## Errors of a download

A download that fails has one of these in its `error`. `<STATUS>` is the HTTP status, and `<REASON>` the error of the
operating system, the network or the archive.

| Error                                                                    | When                                             |
| ------------------------------------------------------------------------ | ------------------------------------------------ |
| `Download of '<URL>' failed with HTTP status <STATUS>.`                  | The server answered with another status than 200 or 206 |
| `Download of '<URL>' was redirected more than 10 times.`                 | The server redirected more than 10 times         |
| `Download of '<URL>' failed: <REASON>`                                   | The connection failed, took more than 30 s, sent no byte for 60 s, or dropped |
| `Download of '<URL>' has digest '<DIGEST>', not its checksum '<DIGEST>'.` | The file is not the one the checksum names      |
| `Path '<PATH>' of the source cannot be read.`                            | The path does not exist, or cannot be read       |
| `Path '<PATH>' of the source changed from '<DIGEST>' to '<DIGEST>' while it was copied.` | The files changed during the copy |
| `Entry '<NAME>' of archive '<FILE>' <PROBLEM>.`                          | An entry leaves its folder, is below a symbolic link, is a hard link to a symbolic link, or is a device |
| `The service restarted, and it never stores the login of a download. Start the download again.` | The service stopped while a download with a login ran |
| `<REASON>`                                                               | The archive cannot be read, such as a `.tar.gz` that is not gzip |

A download that fails leaves nothing in the store.

## Limits

| Limit                                      | Value                       |
| ------------------------------------------ | --------------------------- |
| Downloads that run at a time               | 3                           |
| Rounds over the URLs without a byte        | 4, with waits of 1 s, 2 s and 4 s between them |
| Redirects of an attempt                    | 10                          |
| Time to connect                            | 30 s                        |
| Time without a byte                        | 60 s                        |
| Time a finished download is kept           | 24 hours                    |
| Length of a reference                      | 1 to 253 characters         |
| Path of the socket, on Linux               | At most 106 bytes           |
