package dev.cloudeko.artifacts.tests;

import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.GZIPOutputStream;

class GzipTarArchiveTest extends TarArchiveTest {

  @Override
  String getFileName() {
    return "node-v22.12.0-linux-x64.tar.gz";
  }

  @Override
  OutputStream compress(OutputStream output) throws IOException {
    return new GZIPOutputStream(output);
  }
}
