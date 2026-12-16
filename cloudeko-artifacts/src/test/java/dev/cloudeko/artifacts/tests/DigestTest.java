package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.api.Digest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DigestTest {

  private static final String HEX = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";

  @Test
  void readsTheHexDigitsOfItsText() {
    Digest digest = new Digest("sha256:" + HEX);

    assertThat(digest.getHex()).isEqualTo(HEX);
    assertThat(digest).hasToString("sha256:" + HEX);
  }

  @Test
  void equalsADigestOfTheSameText() {
    assertThat(new Digest("sha256:" + HEX)).isEqualTo(new Digest("sha256:" + HEX));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { HEX, "sha256:2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824",
      "sha256:2cf24dba", "sha512:" + HEX, "sha256:" + HEX + " " })
  void refusesATextThatIsNotADigest(String text) {
    assertThatThrownBy(() -> new Digest(text)).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Digest '" + text + "' is not 'sha256:' and 64 lowercase hex digits.");
  }
}
