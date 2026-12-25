package com.example.ratelimiter.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

class RateLimiterRegistryTest {

    private final RateLimiterRegistry registry = new RateLimiterRegistry();

    @Test
    void registersAndLooksUpByName() {
        RateLimiter api = registry.register(TestLimiters.of("api", (k, p) -> null));

        assertThat(registry.get("api")).isSameAs(api);
        assertThat(registry.find("missing")).isEmpty();
        assertThat(registry.names()).containsExactly("api");
    }

    @Test
    void rejectsDuplicateNames() {
        registry.register(TestLimiters.of("api", (k, p) -> null));

        assertThatIllegalStateException()
                .isThrownBy(() -> registry.register(TestLimiters.of("api", (k, p) -> null)))
                .withMessageContaining("already registered");
    }

    @Test
    void unknownNameListsKnownLimiters() {
        registry.register(TestLimiters.of("api", (k, p) -> null));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.get("nope"))
                .withMessageContaining("nope")
                .withMessageContaining("api");
    }
}
