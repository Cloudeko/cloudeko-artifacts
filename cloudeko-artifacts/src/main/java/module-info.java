module dev.cloudeko.artifacts {

  requires dev.cloudeko.artifacts.api;
  requires io.vertx.auth.common;
  requires io.vertx.grpc.common;
  requires io.vertx.grpc.server;
  requires jdk.unsupported;
  requires org.apache.commons.compress;
  requires org.tukaani.xz;

  exports dev.cloudeko.artifacts;
  exports dev.cloudeko.artifacts.archive.internal to dev.cloudeko.artifacts.tests;
  exports dev.cloudeko.artifacts.download.impl to dev.cloudeko.artifacts.tests;
  exports dev.cloudeko.artifacts.file to dev.cloudeko.artifacts.tests;
}
