package org.example.venn.service;

import org.springframework.test.annotation.DirtiesContext;

/** Closes its context, and so the in-memory database, to give other tests an empty history. */
@DirtiesContext
class H2LoadProcessingTest extends LoadProcessingContract {
}
