# Downloads

A download brings the files of a source into the store. `StartDownload` returns it at once, and the service runs it
in the background, at most 3 at a time, in the order they were started. A program follows a download with
`WatchDownloads`, or reads it with `GetDownload`.

## States

| State       | What it means                                                                   |
| ----------- | ------------------------------------------------------------------------------- |
| `QUEUED`    | The download waits for one of the 3 places                                      |
| `RUNNING`   | The service receives, copies, checks or unpacks the files                       |
| `WAITING`   | Every URL failed in the last round, and the download waits for the next round   |
| `SUCCEEDED` | The artifact is in the store, and `digest` names it                             |
| `FAILED`    | The download gave up, and `error` says why                                      |
| `CANCELLED` | `CancelDownload` stopped it                                                     |

`SUCCEEDED`, `FAILED` and `CANCELLED` are final. The service keeps a download for 24 hours after it finished, then
deletes it.

## One download for each checksum

A download of a checksum that the store has succeeds at once, without a request, and sets its references. A download
of a checksum that another download has not finished yet joins that download: its references are added to it, and
`StartDownload` returns that download. So many programs that start the same file get one download.

A download without a checksum always receives its file, and joins no other download, since only the bytes of the file
tell its digest. Two downloads of the same file both succeed, with the same digest and one artifact.

## Mirrors and retries

An `http` source has one URL or more, each a mirror of the same file. The service tries them in rounds: a round tries
each URL once, in order, and stops at the first that gives the file.

- A URL that fails in a way that can pass, such as a connection that drops, a timeout, or an HTTP status of 408, 429
  or 5xx, is tried again in the next round.
- A URL that fails in any other way, such as an HTTP status of 404 or 401, is not tried again.
- After a round in which every URL failed, the download waits 1 s, then 2 s, then 4 s, and fails after the 4th such
  round, or once no URL is left. A round in which the file grew does not count, so a slow server that drops the
  connection now and then does not fail the download. Without a checksum it counts, as the file starts over.

`attempts` counts the requests, and `url` names the URL of the last one. `error` has the error of the last attempt
that failed, while the download goes on, and the error it failed with once it fails.

## Resume

An attempt goes on from the bytes the file has, with a `Range` request. A server that answers with the whole file
starts the file over. A file whose SHA-256 is not the checksum is deleted, and the download starts it over only when
the bytes came from more than one attempt.

A download without a checksum never goes on from bytes it received: each attempt starts the file over, since nothing
would tell a file made of two versions from the file at the URL.

The service keeps the downloads that have not finished in `downloads/` and their files in `tmp/`. When it starts
again, they go on from the bytes they had, or start over without a checksum. The service never stores a login, so a download whose source has one fails
instead, and the program starts it again.

## Progress

`WatchDownloads` sends each download it names as it is now, then each change of one, such as a new state or attempt,
and about once a second while it receives bytes. It ends once every download it names has finished.
Without IDs, it sends every download and never ends.

`received_bytes` counts the bytes the file has. `total_bytes` is the length of the file when the server sent it.

## Cancel

`CancelDownload` stops a download that has not finished, and deletes what it received. A download that has finished
cannot be cancelled. A download that another one joined is cancelled for every program that started it.
