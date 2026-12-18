package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

abstract class TarArchiveTest extends ArchiveTest {

  abstract OutputStream compress(OutputStream output) throws IOException;

  @Override
  void write(Path file, List<Entry> entries) throws IOException {
    try (TarArchiveOutputStream tar = createTar(file)) {
      for (Entry entry : entries) {
        switch (entry) {
          case FolderEntry folder -> tar.putArchiveEntry(new TarArchiveEntry(folder.name(), true));
          case LinkEntry link -> {
            TarArchiveEntry tarEntry = new TarArchiveEntry(link.name(), TarConstants.LF_SYMLINK, true);
            tarEntry.setLinkName(link.target());
            tar.putArchiveEntry(tarEntry);
          }
          case FileEntry fileEntry -> {
            byte[] content = fileEntry.content().getBytes(StandardCharsets.UTF_8);
            TarArchiveEntry tarEntry = new TarArchiveEntry(fileEntry.name(), true);
            tarEntry.setMode(fileEntry.mode());
            tarEntry.setSize(content.length);
            tar.putArchiveEntry(tarEntry);
            tar.write(content);
          }
        }
        tar.closeArchiveEntry();
      }
    }
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(bytes = { TarConstants.LF_CHR, TarConstants.LF_BLK, TarConstants.LF_FIFO })
  void refusesAnEntryOfAnotherType(byte type) throws IOException {
    Path file = path.resolve(getFileName());
    try (TarArchiveOutputStream tar = createTar(file)) {
      tar.putArchiveEntry(new TarArchiveEntry("dev/null", type, true));
      tar.closeArchiveEntry();
    }
    Archive archive = Archive.create(file).orElseThrow();

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry 'dev/null' of archive '" + file + "' is not a folder, a file or a link.");
  }

  @Test
  @EnabledOnOs({ OS.LINUX, OS.MAC })
  void refusesAHardLinkToASymbolicLink() throws IOException {
    Path file = path.resolve(getFileName());
    try (TarArchiveOutputStream tar = createTar(file)) {
      TarArchiveEntry symbolicLink = new TarArchiveEntry("node/lib/npm", TarConstants.LF_SYMLINK, true);
      symbolicLink.setLinkName("../../npm-cli.js");
      tar.putArchiveEntry(symbolicLink);
      tar.closeArchiveEntry();
      TarArchiveEntry hardLink = new TarArchiveEntry("npm", TarConstants.LF_LINK, true);
      hardLink.setLinkName("node/lib/npm");
      tar.putArchiveEntry(hardLink);
      tar.closeArchiveEntry();
    }
    Archive archive = Archive.create(file).orElseThrow();

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry 'npm' of archive '" + file + "' is a hard link to the symbolic link 'node/lib/npm'.");
  }

  private TarArchiveOutputStream createTar(Path file) throws IOException {
    TarArchiveOutputStream tar = new TarArchiveOutputStream(compress(Files.newOutputStream(file)));
    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
    return tar;
  }
}
