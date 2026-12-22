# Call the service from Java

A Java program calls the service through `ArtifactServiceGrpcClient`, a Vert.x gRPC client.

1. Import the Vert.x BOM `io.vertx:vertx-dependencies` 5.2.1 or later, which sets the version of
   `vertx-grpc-client`, and add the dependencies:

   <!-- x-release-please-released-start-version -->
   ```xml
   <dependency>
     <groupId>dev.cloudeko</groupId>
     <artifactId>cloudeko-artifacts-api</artifactId>
     <version>0.2.0</version>
   </dependency>
   <dependency>
     <groupId>io.vertx</groupId>
     <artifactId>vertx-grpc-client</artifactId>
   </dependency>
   ```
   <!-- x-release-please-released-end -->

2. In a named module, require both:

   ```java
   requires dev.cloudeko.artifacts.api;
   requires io.vertx.grpc.client;
   ```

3. Create the client on the socket of the service, start a download with a reference that keeps its artifact, and
   watch it until it has finished:

   ```java
   import dev.cloudeko.artifacts.api.v1.ArtifactServiceGrpcClient;
   import dev.cloudeko.artifacts.api.v1.DeleteReferenceRequest;
   import dev.cloudeko.artifacts.api.v1.DownloadState;
   import dev.cloudeko.artifacts.api.v1.GetArtifactRequest;
   import dev.cloudeko.artifacts.api.v1.HttpSource;
   import dev.cloudeko.artifacts.api.v1.StartDownloadRequest;
   import dev.cloudeko.artifacts.api.v1.WatchDownloadsRequest;
   import io.vertx.core.Future;
   import io.vertx.core.Vertx;
   import io.vertx.core.net.SocketAddress;
   import io.vertx.grpc.client.GrpcClient;
   import java.util.stream.Collectors;

   Vertx vertx = Vertx.vertx();
   ArtifactServiceGrpcClient artifacts = ArtifactServiceGrpcClient.create(GrpcClient.client(vertx),
       SocketAddress.domainSocketAddress("/var/lib/cloudeko/artifacts/artifacts.sock"));

   StartDownloadRequest request = StartDownloadRequest.newBuilder()
       .setHttp(HttpSource.newBuilder()
           .addUrls("https://repo1.maven.org/maven2/io/vertx/vertx-core/5.2.1/vertx-core-5.2.1.jar")
           .setChecksum("sha256:<64 HEX DIGITS>"))
       .addReferences("my-program/vertx-core")
       .build();

   artifacts.startDownload(request)
       .compose(started -> artifacts.watchDownloads(WatchDownloadsRequest.newBuilder().addIds(started.getId())
           .build()))
       .compose(changes -> changes.collect(Collectors.toList()))
       .map(changes -> changes.getLast())
       .compose(download -> download.getState() == DownloadState.DOWNLOAD_STATE_SUCCEEDED
           ? artifacts.getArtifact(GetArtifactRequest.newBuilder().setDigest(download.getDigest()).build())
           : Future.failedFuture(download.getError()))
       .onSuccess(artifact -> System.out.println(artifact.getFolder()));
   ```

   Replace `<64 HEX DIGITS>` with the SHA-256 of the file. Add more URLs of the same file with `addUrls` to give the
   service mirrors. Without `setChecksum`, the service trusts the file it receives, and `download.getDigest()` is its
   SHA-256: give it to `setChecksum` from then on to get the same file.

4. Once the program no longer needs the files, delete its reference, so that `Prune` can delete them:

   ```java
   artifacts.deleteReference(DeleteReferenceRequest.newBuilder().setName("my-program/vertx-core").build());
   ```

A call that fails with a gRPC status fails its future with `InvalidStatusException`. Its `actualStatus()` returns
the status, as [Artifact service](../reference/artifact-service.md#errors-of-a-call) lists them.
