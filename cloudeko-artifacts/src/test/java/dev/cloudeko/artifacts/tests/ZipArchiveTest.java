package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.Test;

class ZipArchiveTest extends ArchiveTest {

  @Override
  String getFileName() {
    return "node-v22.12.0-win-x64.zip";
  }

  @Override
  void write(Path file, List<Entry> entries) throws IOException {
    try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(file)) {
      for (Entry entry : entries) {
        ZipArchiveEntry zipEntry = new ZipArchiveEntry(entry.name());
        switch (entry) {
          case FolderEntry _ -> zip.putArchiveEntry(zipEntry);
          case LinkEntry link -> {
            zipEntry.setUnixMode(UnixStat.LINK_FLAG | 0777);
            zip.putArchiveEntry(zipEntry);
            zip.write(link.target().getBytes(StandardCharsets.UTF_8));
          }
          case FileEntry fileEntry -> {
            zipEntry.setUnixMode(fileEntry.mode());
            zip.putArchiveEntry(zipEntry);
            zip.write(fileEntry.content().getBytes(StandardCharsets.UTF_8));
          }
        }
        zip.closeArchiveEntry();
      }
    }
  }

  @Test
  void takesAJarForAFileThatIsNoArchive() {
    assertThat(Archive.create(Path.of("weather-1.4.0.jar"))).isEmpty();
  }
}
