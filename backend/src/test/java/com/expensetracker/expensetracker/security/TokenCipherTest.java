package com.expensetracker.expensetracker.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenCipherTest {

    private static final String TOKEN = "access-sandbox-0f1e2d3c";
    private final TokenCipher cipher = new TokenCipher("", "a-jwt-secret");

    @Test
    void whatIsStoredHidesTheTokenAndReadsBack() {
        String stored = cipher.encrypt(TOKEN);
        assertThat(stored).doesNotContain("access").startsWith("enc:v1:").hasSizeLessThan(255);
        assertThat(cipher.decrypt(stored)).isEqualTo(TOKEN);
    }

    @Test
    void theSameTokenLooksDifferentEachTime() {
        assertThat(cipher.encrypt(TOKEN)).isNotEqualTo(cipher.encrypt(TOKEN));
    }

    @Test
    void aTokenStoredBeforeEncryptionStillReads() {
        assertThat(cipher.decrypt(TOKEN)).isEqualTo(TOKEN);
        assertThat(cipher.decrypt(null)).isNull();
    }

    @Test
    void theWrongKeyOrAnAlteredValueNeverGivesAToken() {
        String stored = cipher.encrypt(TOKEN);
        assertThat(new TokenCipher("another-key", "a-jwt-secret").decrypt(stored)).isEqualTo(stored);

        char middle = stored.charAt(30);
        String altered = stored.substring(0, 30) + (middle == 'A' ? 'B' : 'A') + stored.substring(31);
        assertThat(cipher.decrypt(altered)).isEqualTo(altered);
        assertThat(cipher.decrypt("enc:v1:%%%")).isEqualTo("enc:v1:%%%");
        assertThat(cipher.decrypt("enc:v1:")).isEqualTo("enc:v1:");
    }

    @Test
    void savingAnUnreadableValueKeepsItSoTheOldKeyCanStillOpenIt() {
        String stored = cipher.encrypt(TOKEN);
        TokenCipher changed = new TokenCipher("another-key", "a-jwt-secret");
        String savedAgain = changed.encrypt(changed.decrypt(stored));
        assertThat(cipher.decrypt(savedAgain)).isEqualTo(TOKEN);
    }

    @Test
    void aKeyOfItsOwnSurvivesANewJwtSecret() {
        String stored = new TokenCipher("own-key", "old-secret").encrypt(TOKEN);
        assertThat(new TokenCipher("own-key", "new-secret").decrypt(stored)).isEqualTo(TOKEN);
    }
}
