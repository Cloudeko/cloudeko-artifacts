package dev.cloudeko.artifacts.archive.impl;

import java.io.IOException;
import java.io.InputStream;

/**
 * The compression of a tar: the stage of its pipeline that turns the bytes of the file into the bytes of the tar.
 */
public sealed interface Compression permits GzipCompression, XzCompression {

  /**
   * @param compressed the bytes of the file
   * @return the bytes of the tar, read from the compressed bytes as they are read
   * @throws IOException when the compressed bytes do not start as this compression starts
   */
  InputStream decompress(InputStream compressed) throws IOException;
}
