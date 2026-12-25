package com.example.ratelimiter.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class RateLimitKeysTest {

    @Test
    void keepsShortKeys() {
        assertThat(RateLimitKeys.normalize("user-42")).isEqualTo("user-42");
    }

    @Test
    void hashesLongKeysDeterministically() {
        String longKey = "x".repeat(500);

        String normalized = RateLimitKeys.normalize(longKey);

        assertThat(normalized).startsWith("sha256:").hasSize("sha256:".length() + 64);
        assertThat(RateLimitKeys.normalize(longKey)).isEqualTo(normalized);
        assertThat(RateLimitKeys.normalize("y".repeat(500))).isNotEqualTo(normalized);
    }

    @Test
    void rejectsBlankKeys() {
        assertThatIllegalArgumentException().isThrownBy(() -> RateLimitKeys.normalize(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> RateLimitKeys.normalize(null));
    }
}
