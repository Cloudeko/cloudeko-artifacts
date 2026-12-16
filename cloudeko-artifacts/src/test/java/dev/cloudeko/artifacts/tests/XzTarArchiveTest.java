package dev.cloudeko.artifacts.tests;

import java.io.IOException;
import java.io.OutputStream;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.XZOutputStream;

class XzTarArchiveTest extends TarArchiveTest {

  @Override
  String getFileName() {
    return "node-v22.12.0-linux-x64.tar.xz";
  }

  @Override
  OutputStream compress(OutputStream output) throws IOException {
    return new XZOutputStream(output, new LZMA2Options());
  }
}
