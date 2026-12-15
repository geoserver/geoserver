/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.importer.job;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.geoserver.importer.ImportContext;
import org.geoserver.importer.ImporterInfo;
import org.geoserver.importer.ImporterTestSupport;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class JobQueueTest extends ImporterTestSupport {

    private static long defaultPeriodMillis;

    private JobQueue queue;

    @BeforeClass
    public static void shortenCleanerPeriod() {
        defaultPeriodMillis = JobQueue.cleanerPeriodMillis;
        JobQueue.cleanerPeriodMillis = 100;
    }

    @AfterClass
    public static void restoreCleanerPeriod() {
        JobQueue.cleanerPeriodMillis = defaultPeriodMillis;
    }

    @Before
    public void createQueue() {
        queue = new JobQueue();
    }

    @After
    public void shutdownQueue() {
        queue.shutdown();
    }

    /** The queue deletes a marked folder together with its content. */
    @Test
    public void testMarkedFolder() throws IOException {
        File folder = createUploadFolder();
        new File(folder, "data.txt").createNewFile();
        new File(folder, ".clean-me").createNewFile();

        queue.deleteMarkedFolders();

        assertFalse(folder.exists());
    }

    @Test
    public void testUnmarkedFolder() throws IOException {
        File folder = createUploadFolder();
        new File(folder, "data.txt").createNewFile();

        queue.deleteMarkedFolders();

        assertTrue(new File(folder, "data.txt").exists());
    }

    /** The cleaner keeps running after a run that failed. */
    @Test
    public void testUploadRootFailure() throws IOException {
        ImporterInfo configuration = importer.getConfiguration();
        File plainFile = File.createTempFile("plain", ".txt", new File("target"));
        try {
            // a folder cannot be created below a plain file, so reading the upload root fails
            ImporterInfo broken = importer.getConfiguration();
            broken.setUploadRoot(new File(plainFile, "uploads").getAbsolutePath());
            importer.setConfiguration(broken);

            // a run removes the completed job, then fails on the upload root
            queue.submit(new CompletedImport());
            await().atMost(10, SECONDS).until(() -> queue.getTasks().isEmpty());

            // only a later run can remove this one
            queue.submit(new CompletedImport());
            await().atMost(10, SECONDS).until(() -> queue.getTasks().isEmpty());
        } finally {
            importer.setConfiguration(configuration);
            plainFile.delete();
        }
    }

    /** A job that ends at once, with a context that the cleaner removes from the queue. */
    private static class CompletedImport extends Job<ImportContext> {
        @Override
        protected ImportContext call(ProgressMonitor monitor) {
            ImportContext context = new ImportContext();
            context.setState(ImportContext.State.COMPLETE);
            return context;
        }
    }

    private File createUploadFolder() throws IOException {
        return Files.createTempDirectory(importer.getUploadRoot().toPath(), "tmp")
                .toFile();
    }
}
