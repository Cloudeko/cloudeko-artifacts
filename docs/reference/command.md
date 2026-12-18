# Command

```sh
cloudeko-artifacts <DATA_DIR> <SOCKET>
```

| Argument     | What it is                                                                       |
| ------------ | -------------------------------------------------------------------------------- |
| `<DATA_DIR>` | The folder of the artifacts. The service creates it when it is missing           |
| `<SOCKET>`   | The path of the Unix domain socket to serve on. Its folder must exist            |

The service reads its proxy from `HTTP_PROXY`, `HTTPS_PROXY` and `NO_PROXY`, as
[Artifact service](artifact-service.md#sources) describes. The service runs until it gets `SIGINT` or `SIGTERM`. It
then stops its downloads, which go on from the bytes they had at its next start. A second signal while it stops ends
it at once.

## Files

| File                                  | What it is                                                                          |
| ------------------------------------- | ----------------------------------------------------------------------------------- |
| `<DATA_DIR>/sha256/<HEX>/files/`      | The read-only files of the artifact of digest `sha256:<HEX>`                        |
| `<DATA_DIR>/sha256/<HEX>/artifact.pb` | The record of the artifact. A folder without it is not an artifact, and `Prune` deletes it |
| `<DATA_DIR>/references`               | The references, a line for each: its name, a space and its digest                   |
| `<DATA_DIR>/downloads/<ID>.pb`        | Each download, kept for 24 hours after it finished. It never has a login            |
| `<DATA_DIR>/tmp/<ID>/`                | What a download that has not finished received. The service deletes a folder of no such download when it starts |
| `<SOCKET>`                            | The socket. The service deletes a file left at this path before it starts, and deletes the socket when it stops |

The service never deletes an artifact on its own. `Prune` deletes those that no reference keeps.

## Exit codes

| Code | When                                         |
| ---- | -------------------------------------------- |
| `0`  | The service stopped after a signal           |
| `1`  | The service cannot start                     |
| `2`  | The arguments are not two paths              |
| `128` plus the number of the signal | A second signal came while the service stopped |

## Start errors

When the service cannot start, it prints one of these errors to the standard error stream and exits with `1`.
`<REASON>` is the error of the operating system, such as `No such file or directory`:

| Error                                                   | Cause                                                       |
| ------------------------------------------------------- | ----------------------------------------------------------- |
| `Variable '<NAME>' is not the URL of a proxy.`          | `HTTP_PROXY` or `HTTPS_PROXY` cannot be parsed. The error never has its value, which can hold a password |
| `Variable '<NAME>' is not the URL of an HTTP proxy.`    | `HTTP_PROXY` or `HTTPS_PROXY` has another scheme than `http`, or no host |
| `Data folder '<DATA_DIR>' cannot be created: <REASON>`  | `<DATA_DIR>` is a file, or its parent folder cannot be written |
| `References file '<DATA_DIR>/references' cannot be read: <REASON>` | The file cannot be read, or has a line that is not a reference |
| `Download file '<FILE>' cannot be read: <REASON>`       | A file in `<DATA_DIR>/downloads/` cannot be read, or is not a download |
| `Socket '<SOCKET>' cannot be opened: <REASON>`          | The folder of the socket is missing, or the path has more than 106 bytes on Linux |
