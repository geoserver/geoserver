/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.geoserver.wps.WPSStorageCleaner.SCAN_MARKER;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.mockito.Mockito.mock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.geoserver.platform.resource.FileSystemResourceStore;
import org.geoserver.platform.resource.NullLockProvider;
import org.geoserver.platform.resource.Resource.Lock;
import org.geoserver.wps.executor.ProcessStatusTracker;
import org.geoserver.wps.resource.DefaultProcessArtifactsStore;
import org.geoserver.wps.resource.ProcessArtifactsStore;
import org.geoserver.wps.resource.WPSResourceManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Checks how several nodes that share one output directory divide the resource scan. Each run of a cleaner stands for
 * one firing of the timer on that node.
 */
public class WPSStorageCleanerTest {

    private static final long EXPIRATION_MILLIS = 60_000;

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File outputDirectory;
    private File marker;
    private ExecutorService executor;

    @Before
    public void setUp() throws IOException {
        outputDirectory = temporaryFolder.newFolder("wps");
        marker = new File(outputDirectory, SCAN_MARKER);
        executor = Executors.newCachedThreadPool();
    }

    @After
    public void shutdownExecutor() {
        executor.shutdownNow();
    }

    /** One cluster node, with its own cleaner, resource manager and resource store on the shared output directory */
    private static class Node {
        final AtomicInteger scans = new AtomicInteger();
        final AtomicInteger locks = new AtomicInteger();
        final WPSStorageCleaner cleaner;

        Node(File outputDirectory) throws Exception {
            WPSResourceManager resources = new WPSResourceManager(null) {
                @Override
                public void cleanExpiredResources(long expirationThreshold, ProcessStatusTracker tracker) {
                    scans.incrementAndGet();
                    scan(() -> super.cleanExpiredResources(expirationThreshold, tracker));
                }
            };
            resources.setApplicationContext(null);
            FileSystemResourceStore resourceStore = new FileSystemResourceStore(outputDirectory);
            resourceStore.setLockProvider(new NullLockProvider() {
                @Override
                public Lock acquire(String path) {
                    locks.incrementAndGet();
                    return super.acquire(path);
                }
            });
            ((DefaultProcessArtifactsStore) resources.getArtifactsStore()).setResourceStore(resourceStore);

            ProcessStatusTracker tracker = new ProcessStatusTracker();
            tracker.setApplicationContext(null);
            cleaner = new WPSStorageCleaner(resources, tracker);
            cleaner.setExpirationDelay(EXPIRATION_MILLIS);
        }

        /** Runs the scan of the output directory, a subclass can delay it or make it fail */
        void scan(Runnable scan) {
            scan.run();
        }

        int run() {
            cleaner.run();
            return scans.get();
        }
    }

    /** Creates the directory of an execution, with one output file, last modified at the given age */
    private File executionDirectory(String executionId, long ageMillis) throws IOException {
        File directory = new File(outputDirectory, executionId);
        File out = new File(directory, "out");
        File result = new File(out, "result.txt");
        assertTrue(out.mkdirs());
        Files.writeString(result.toPath(), "result");

        long lastModified = System.currentTimeMillis() - ageMillis;
        assertTrue(result.setLastModified(lastModified));
        assertTrue(out.setLastModified(lastModified));
        assertTrue(directory.setLastModified(lastModified));
        return directory;
    }

    /** A node that shares the directory with nobody scans at every run */
    @Test
    public void testSingleNode() throws Exception {
        Node node = new Node(outputDirectory);
        File expired = executionDirectory("expired", 2 * EXPIRATION_MILLIS);
        File recent = executionDirectory("recent", 0);

        assertEquals(1, node.run());
        assertFalse(expired.exists());
        assertTrue(recent.exists());
        assertEquals(2, node.run());
        assertEquals(3, node.run());
    }

    /** The node that finds no marker scans and keeps scanning, the others skip from their first run */
    @Test
    public void testNodesInSequence() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);
        Node third = new Node(outputDirectory);

        for (int round = 1; round <= 4; round++) {
            first.run();
            second.run();
            third.run();
        }

        assertEquals(4, first.scans.get());
        assertEquals(0, second.scans.get());
        assertEquals(0, third.scans.get());
    }

    /**
     * Nodes that run in the same instant can read the marker before another one writes it, so more than one can scan in
     * a round: the design allows it, as the scan only deletes. The test checks the bounds that hold with any thread
     * interleaving. The first round has at least one scan, by the node that reads first and finds no marker. A round
     * has at most one scan per node. Two rounds in a row always have a scan: a round with none happens only when a node
     * reads the marker while another one is writing it. The expired resources are removed as with a single node. Once
     * the nodes run one after the other again, a round has a single scan.
     */
    @Test
    public void testNodesTogether() throws Exception {
        int nodeCount = 8;
        int rounds = 10;
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < nodeCount; i++) {
            nodes.add(new Node(outputDirectory));
        }
        File recent = executionDirectory("recent", 0);

        List<Integer> scansPerRound = new ArrayList<>();
        int scansBefore = 0;
        for (int round = 0; round < rounds; round++) {
            File expired = executionDirectory("expired" + round, 2 * EXPIRATION_MILLIS);

            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> runs = new ArrayList<>();
            for (Node node : nodes) {
                runs.add(executor.submit(() -> {
                    start.await();
                    return node.run();
                }));
            }
            start.countDown();
            int scansAfter = 0;
            for (Future<Integer> run : runs) {
                scansAfter += run.get(30, SECONDS);
            }
            scansPerRound.add(scansAfter - scansBefore);
            scansBefore = scansAfter;

            // a round without scans leaves the directory to the next one
            if (scansPerRound.get(round) > 0) {
                assertFalse(expired.exists());
            }
        }

        assertThat(scansPerRound.toString(), scansPerRound.get(0), greaterThanOrEqualTo(1));
        for (int round = 1; round < rounds; round++) {
            int twoRounds = scansPerRound.get(round - 1) + scansPerRound.get(round);
            assertThat(scansPerRound.toString(), scansPerRound.get(round), lessThanOrEqualTo(nodeCount));
            assertThat(scansPerRound.toString(), twoRounds, greaterThanOrEqualTo(1));
        }
        assertTrue(recent.exists());

        // back in sequence, the second round has a single scan again
        for (Node node : nodes) {
            node.run();
        }
        int scansInSequence = 0;
        for (Node node : nodes) {
            int scansBeforeRun = node.scans.get();
            scansInSequence += node.run() - scansBeforeRun;
        }
        assertEquals(1, scansInSequence);
    }

    /** A node that reads an old copy of the marker, as a network file system cache can return, scans once more */
    @Test
    public void testStaleMarker() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);
        assertEquals(1, first.run());
        assertEquals(0, second.run());
        String seenBySecond = Files.readString(marker.toPath());
        assertEquals(2, first.run());
        assertNotEquals(seenBySecond, Files.readString(marker.toPath()));

        // the second node gets the content it has already seen
        Files.writeString(marker.toPath(), seenBySecond);

        assertEquals(1, second.run());
        assertEquals(2, first.run());
        assertEquals(2, second.run());
        assertEquals(2, first.run());
    }

    /** Without the marker the first node that runs scans and writes it again */
    @Test
    public void testMarkerDeleted() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);
        assertEquals(1, first.run());
        assertEquals(0, second.run());

        assertTrue(marker.delete());

        assertEquals(1, second.run());
        assertTrue(marker.isFile());
        assertEquals(1, first.run());
    }

    /** A marker that can be neither read nor written, here a directory in its place, makes every node scan */
    @Test
    public void testMarkerUnusable() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);
        assertEquals(1, first.run());
        assertEquals(0, second.run());
        File expired = executionDirectory("expired", 2 * EXPIRATION_MILLIS);

        assertTrue(marker.delete());
        assertTrue(marker.mkdir());

        assertEquals(2, first.run());
        assertFalse(expired.exists());
        assertEquals(1, second.run());
        assertEquals(3, first.run());
        assertEquals(2, second.run());
    }

    /** With a marker that can be read but not written, a node scans at every run once it has read the marker */
    @Test
    public void testMarkerReadOnly() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);
        assertEquals(1, first.run());
        assertEquals(0, second.run());

        assertTrue(marker.setWritable(false));
        assumeFalse("The user can write read only files", Files.isWritable(marker.toPath()));

        assertEquals(2, first.run());
        assertEquals(1, second.run());
        assertEquals(3, first.run());
        assertEquals(2, second.run());
    }

    /** An empty marker, as a node finds it while another one is writing, counts as a write by another node */
    @Test
    public void testMarkerEmpty() throws Exception {
        Node node = new Node(outputDirectory);
        assertEquals(1, node.run());

        Files.writeString(marker.toPath(), "");

        assertEquals(1, node.run());
        assertEquals(2, node.run());
    }

    /** When a node writes the marker and stops before scanning, another node scans at its second run after that */
    @Test
    public void testNodeStopsBeforeScan() throws Exception {
        Node stopping = new Node(outputDirectory) {
            @Override
            void scan(Runnable scan) {
                throw new IllegalStateException("Node stopped");
            }
        };
        Node survivor = new Node(outputDirectory);
        File expired = executionDirectory("expired", 2 * EXPIRATION_MILLIS);

        stopping.run();

        assertEquals(0, survivor.run());
        assertTrue(expired.exists());
        assertEquals(1, survivor.run());
        assertFalse(expired.exists());
    }

    /** Reading and writing the marker takes no lock from the lock provider of the resource store */
    @Test
    public void testMarkerWithoutLocks() throws Exception {
        Node first = new Node(outputDirectory);
        Node second = new Node(outputDirectory);

        for (int round = 1; round <= 3; round++) {
            first.run();
            second.run();
        }

        assertEquals(3, first.scans.get());
        assertEquals(0, second.scans.get());
        assertEquals(0, first.locks.get());
        assertEquals(0, second.locks.get());
    }

    /** A node that starts and finds a marker skips its first scan, since it cannot tell how old the marker is */
    @Test
    public void testNodeRestart() throws Exception {
        Node node = new Node(outputDirectory);
        assertEquals(1, node.run());

        Node restarted = new Node(outputDirectory);

        assertEquals(0, restarted.run());
        assertEquals(1, restarted.run());
        assertEquals(2, restarted.run());
    }

    /** A node that is still scanning does not hold back the other nodes, and one of them scans at its second run */
    @Test
    public void testSlowScan() throws Exception {
        CountDownLatch scanning = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Node slow = new Node(outputDirectory) {
            @Override
            void scan(Runnable scan) {
                scanning.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        Node other = new Node(outputDirectory);

        Future<Integer> slowRun = executor.submit(slow::run);
        assertTrue(scanning.await(30, SECONDS));
        int firstRun = executor.submit(other::run).get(30, SECONDS);
        int secondRun = executor.submit(other::run).get(30, SECONDS);
        release.countDown();
        slowRun.get(30, SECONDS);

        assertEquals(0, firstRun);
        assertEquals(1, secondRun);
    }

    /** A store that keeps the artifacts elsewhere has no marker, and the node scans at every run */
    @Test
    public void testOtherArtifactsStore() throws Exception {
        AtomicInteger scans = new AtomicInteger();
        ProcessArtifactsStore artifactsStore = mock(ProcessArtifactsStore.class);
        WPSResourceManager resources = new WPSResourceManager(null) {
            @Override
            public ProcessArtifactsStore getArtifactsStore() {
                return artifactsStore;
            }

            @Override
            public void cleanExpiredResources(long expirationThreshold, ProcessStatusTracker tracker) {
                scans.incrementAndGet();
            }
        };
        ProcessStatusTracker tracker = new ProcessStatusTracker();
        tracker.setApplicationContext(null);
        WPSStorageCleaner cleaner = new WPSStorageCleaner(resources, tracker);
        cleaner.setExpirationDelay(EXPIRATION_MILLIS);

        cleaner.run();
        cleaner.run();

        assertEquals(2, scans.get());
        assertFalse(marker.exists());
    }
}
