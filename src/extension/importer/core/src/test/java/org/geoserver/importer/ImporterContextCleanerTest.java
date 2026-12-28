/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.importer;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

/** Tests the periodic runs of the {@link ImporterContextCleaner} that the importer schedules at startup */
public class ImporterContextCleanerTest extends ImporterTestSupport {

    private static long defaultPeriodMillis;

    @BeforeClass
    public static void shortenCleanerPeriod() {
        defaultPeriodMillis = Importer.cleanerPeriodMillis;
        Importer.cleanerPeriodMillis = 100;
    }

    @AfterClass
    public static void restoreCleanerPeriod() {
        Importer.cleanerPeriodMillis = defaultPeriodMillis;
    }

    /** The scheduler keeps running the cleaner after a run that failed. */
    @Test
    public void testStoreFailure() {
        ImportStore workingStore = importer.contextStore;
        AtomicInteger failedRuns = new AtomicInteger();
        importer.contextStore = new MemoryImportStore() {
            @Override
            public void query(ImportVisitor visitor) {
                failedRuns.incrementAndGet();
                throw new IllegalStateException("Simulated store failure");
            }
        };

        try {
            await().atMost(10, SECONDS).until(failedRuns::get, greaterThanOrEqualTo(2));
        } finally {
            importer.contextStore = workingStore;
        }
    }
}
