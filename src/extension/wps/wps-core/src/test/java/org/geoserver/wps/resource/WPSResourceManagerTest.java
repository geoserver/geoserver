/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.resource;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;
import org.apache.commons.io.FileUtils;
import org.geoserver.platform.GeoServerResourceLoader;
import org.geoserver.platform.resource.FileSystemResourceStore;
import org.geoserver.platform.resource.Resource;
import org.geoserver.wps.WPSException;
import org.geoserver.wps.WPSTestSupport;
import org.geoserver.wps.executor.ExecutionStatus;
import org.geoserver.wps.executor.ProcessState;
import org.geoserver.wps.executor.ProcessStatusTracker;
import org.geotools.feature.NameImpl;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.scheduling.concurrent.ScheduledExecutorTask;

public class WPSResourceManagerTest extends WPSTestSupport {

    WPSResourceManager resourceMgr;

    GeoServerResourceLoader resourceLoader;

    ProcessStatusTracker tracker;

    private static final File WPS_RESOURCE_DIR = new File("target/gs_datadir/tmp/wps");

    @Before
    public void setUpInternal() throws Exception {
        resourceLoader = getResourceLoader();
        resourceMgr = new WPSResourceManager(resourceLoader);
        resourceMgr.setApplicationContext(applicationContext);

        if (WPS_RESOURCE_DIR.exists()) {
            FileUtils.deleteDirectory(WPS_RESOURCE_DIR);
        }
        WPS_RESOURCE_DIR.mkdirs();
        FileSystemResourceStore resourceStore = new FileSystemResourceStore(WPS_RESOURCE_DIR);
        DefaultProcessArtifactsStore artifactsStore = (DefaultProcessArtifactsStore) resourceMgr.getArtifactsStore();
        artifactsStore.setResourceStore(resourceStore);

        tracker = new ProcessStatusTracker();
        tracker.setApplicationContext(null);
    }

    @After
    public void cleanUp() throws Exception {
        if (WPS_RESOURCE_DIR.exists()) {
            FileUtils.deleteDirectory(WPS_RESOURCE_DIR);
        }
    }

    @Test
    public void testAddResourceNoExecutionId() throws Exception {
        File f = File.createTempFile("dummy", "dummy", new File("target"));
        resourceMgr.addResource(new WPSFileResource(f));
    }

    @Test
    public void testCleanupResource() throws Exception {
        String executionId = resourceMgr.getExecutionId(true);

        // Output resource
        Resource result = resourceMgr.getOutputResource(executionId, "test.txt");
        File file = result.file();
        try (FileOutputStream fos = new FileOutputStream(file)) {
            // Write some dummy content
            fos.write("dummy".getBytes());
        }

        // Temporary resource
        Resource temp = resourceMgr.getTemporaryResource("tmp");
        File tempFile = temp.file();
        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
            // Write some content
            fos.write("temptemptemp".getBytes());
        }

        assertTrue(file.exists());
        assertTrue(tempFile.exists());

        // Check the processId folder exists
        File processDir = new File(WPS_RESOURCE_DIR, executionId);
        assertTrue(processDir.exists());
        assertTrue(processDir.isDirectory());
        assertEquals(2, processDir.listFiles().length); // 2 subfolders exists (out and tmp)

        // Sleep a few milliseconds
        Thread.sleep(2);
        resourceMgr.cleanExpiredResources(System.currentTimeMillis(), tracker);

        // Check the processId folder doesn't exist anymore
        assertFalse(processDir.exists());
    }

    /** The cleanup keeps the resources of every execution that has not completed, whatever their age */
    @Test
    public void testCleanupKeepsRunning() throws Exception {
        String runningId = "running";
        resourceMgr.getOutputResource(runningId, "running.txt").file();
        ExecutionStatus running = new ExecutionStatus(new NameImpl("test"), runningId, true);
        running.setPhase(ProcessState.RUNNING);
        tracker.getStore().save(running);
        String orphanId = "orphan";
        resourceMgr.getOutputResource(orphanId, "orphan.txt").file();

        // a threshold in the future makes every resource old enough to be removed
        resourceMgr.cleanExpiredResources(System.currentTimeMillis() + 1000, tracker);

        assertTrue(new File(WPS_RESOURCE_DIR, runningId).exists());
        assertFalse(new File(WPS_RESOURCE_DIR, orphanId).exists());
    }

    @Test
    public void testGetExternalOutputFileDisabled() throws Exception {
        // null output directory
        this.resourceMgr.setExternalOutputDirectory(null);
        checkOutputFileException("foo", null, WPSException.class, "Writing to external output files is disabled");

        // empty output directory
        this.resourceMgr.setExternalOutputDirectory("");
        checkOutputFileException("foo", null, WPSException.class, "Writing to external output files is disabled");

        // output directory all spaces
        this.resourceMgr.setExternalOutputDirectory("    ");
        checkOutputFileException("foo", null, WPSException.class, "Writing to external output files is disabled");
    }

    @Test
    public void testGetExternalOutputFileEnabled() throws Exception {
        this.resourceMgr.setExternalOutputDirectory("file:test");

        // path traversal throws exception
        checkOutputFileException(
                "foo/../../", "bar", IllegalArgumentException.class, "Output file contains invalid '..' in path");
        checkOutputFileException(
                "foo", "../../bar", IllegalArgumentException.class, "Output file contains invalid '..' in path");

        // output file outside of the allowed directory
        String path1 = new File(resourceLoader.getBaseDirectory(), "foo").getAbsolutePath();
        checkOutputFileException(path1, "bar", WPSException.class, "Output file is not in the allowed directory");

        // valid absolute output file path
        File expected = new File(resourceLoader.getBaseDirectory(), "test/foo/bar").getAbsoluteFile();
        assertEquals(expected, this.resourceMgr.getExternalOutputFile(expected.getPath(), null));
        String path2 = new File(resourceLoader.getBaseDirectory(), "test/foo").getAbsolutePath();
        assertEquals(expected, this.resourceMgr.getExternalOutputFile(path2, "bar"));

        // valid relative output file path
        assertEquals(expected, this.resourceMgr.getExternalOutputFile("foo/bar", null));
        assertEquals(expected, this.resourceMgr.getExternalOutputFile("foo", "bar"));
    }

    private void checkOutputFileException(String path, String file, Class<? extends Exception> clazz, String message) {
        Exception exception = assertThrows(clazz, () -> this.resourceMgr.getExternalOutputFile(path, file));
        assertEquals(message, exception.getMessage());
    }

    /** Without the system properties the storage cleaner starts after 10 seconds and runs every 60 */
    @Test
    public void testDefaultCleanerTiming() {
        ScheduledExecutorTask task = applicationContext.getBean("wpsStorageCleanerTask", ScheduledExecutorTask.class);
        assertEquals(TimeUnit.SECONDS, task.getTimeUnit());
        assertEquals(10, task.getDelay());
        assertEquals(60, task.getPeriod());
    }
}
