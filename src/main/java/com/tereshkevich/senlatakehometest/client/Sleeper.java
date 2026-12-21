package com.tereshkevich.senlatakehometest.client;

import java.time.Duration;

/**
 * Abstraction over sleeping between retries, replaceable in tests.
 */
@FunctionalInterface
public interface Sleeper {

    void sleep(Duration duration) throws InterruptedException;
}
