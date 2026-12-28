/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TimerTask;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.naming.ConfigurationException;
import org.geoserver.wps.executor.ProcessStatusTracker;
import org.geoserver.wps.resource.DefaultProcessArtifactsStore;
import org.geoserver.wps.resource.WPSResourceManager;
import org.geotools.util.logging.Logging;

/**
 * Cleans up the temporary storage directory for WPS, as well as the stored process statuses.
 *
 * @author Andrea Aime - GeoSolutions
 */
public class WPSStorageCleaner extends TimerTask {

    private static final Logger LOGGER = Logging.getLogger(WPSStorageCleaner.class);

    /** Name of the file, in the root of the output directory, that holds the token of the last resource scan */
    static final String SCAN_MARKER = ".last-cleanup";

    private volatile long expirationDelay;

    /** The marker token this node read or wrote at its previous run */
    private volatile String lastToken;

    // collaborators don’t change after construction
    private final WPSResourceManager resourceManager;
    private final ProcessStatusTracker statusTracker;

    public WPSStorageCleaner(WPSResourceManager resourceManager, ProcessStatusTracker statusTracker)
            throws IOException, ConfigurationException {
        this.resourceManager = resourceManager;
        this.statusTracker = statusTracker;
    }

    @Override
    public void run() {
        try {
            // snapshot the volatile once
            final long delay = this.expirationDelay;
            if (resourceManager.getArtifactsStore() == null || delay == 0L) {
                return;
            }

            // compute expiration threshold and clean
            final long expirationThreshold = System.currentTimeMillis() - delay;
            statusTracker.cleanExpiredStatuses(expirationThreshold);
            if (anotherNodeScanned()) {
                return;
            }
            resourceManager.cleanExpiredResources(expirationThreshold, statusTracker);
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Error occurred while trying to clean up old WPS resources from temp storage", e);
        }
    }

    /**
     * Tells if another node of the cluster scanned the shared output directory since the previous run of this node.
     *
     * <p>The nodes share one marker file in the output directory. A node writes a new random token in the marker right
     * before it scans. At each run a node reads the marker and compares it with the token it saw at its previous run:
     *
     * <ul>
     *   <li>The token changed: another node scanned in the meantime, so this node skips the scan.
     *   <li>The token is the same: no node scanned since the previous run, so this node writes a new token and scans.
     *   <li>The marker is missing or unreadable: this node writes a new token and scans.
     * </ul>
     *
     * <p>A node at its first run has no previous token, so a marker it finds counts as changed and the node skips the
     * scan. A node that starts cannot tell how old the marker is, and at the next run it knows.
     *
     * <p>For example, with nodes A and B that run every 60 seconds:
     *
     * <pre>{@code
     * 00:00  A  finds no marker       writes t1, scans
     * 00:20  B  reads t1, first run   skips
     * 01:00  A  reads t1, had t1      writes t2, scans
     * 01:20  B  reads t2, had t1      skips
     *        A  stops
     * 02:20  B  reads t2, had t2      writes t3, scans
     * }</pre>
     *
     * <p>Two nodes scan at the same time in two cases:
     *
     * <ul>
     *   <li>Both read the marker within the few milliseconds before one of them writes it.
     *   <li>A scan takes longer than the period. The scanning node writes no token until its next run, so another node
     *       finds the token unchanged and starts its own scan.
     * </ul>
     *
     * <p>The extra scan is harmless: a scan only deletes expired files, and deleting them twice changes nothing.
     *
     * <p>The check compares the content of the marker and ignores its modification time. The clocks of the nodes and of
     * the file server can differ, and a network file system can report an old modification time.
     *
     * <p>A node that cannot write the marker scans anyway, and scans again at every run. A broken marker makes the
     * nodes repeat the scan, it never stops the cleanup.
     *
     * @return true if another node scanned, so this node skips the scan
     */
    private boolean anotherNodeScanned() {
        if (!(resourceManager.getArtifactsStore() instanceof DefaultProcessArtifactsStore store)) {
            return false;
        }
        // Use plain file access for the marker. Resource.in() and out() take a file lock, and a lock can hang on a
        // network file system that stalls.
        Path marker = store.getRootDirectory().toPath().resolve(SCAN_MARKER);

        String token = readToken(marker);
        if (token != null && !token.equals(lastToken)) {
            lastToken = token;
            LOGGER.fine(() -> "Skipping the WPS resource scan, another node wrote the marker, path=" + marker);
            return true;
        }

        // write the marker before the scan, so the other nodes skip at their next run
        String newToken = UUID.randomUUID().toString();
        try {
            Files.writeString(marker, newToken);
            lastToken = newToken;
        } catch (IOException e) {
            LOGGER.log(Level.FINE, e, () -> "Cannot write the WPS cleanup marker, path=" + marker);
        }
        return false;
    }

    /** Returns the content of the marker, or null if the marker is missing or cannot be read */
    private String readToken(Path marker) {
        try {
            return Files.readString(marker);
        } catch (IOException e) {
            LOGGER.log(Level.FINE, e, () -> "Cannot read the WPS cleanup marker, path=" + marker);
            return null;
        }
    }

    /**
     * The file expiration delay in milliseconds. A file will be deleted when it's been around more than
     * {@code expirationDelay}.
     */
    public long getExpirationDelay() {
        return expirationDelay;
    }

    /** Sets the temp file expiration delay (milliseconds). */
    public void setExpirationDelay(long expirationDelay) {
        this.expirationDelay = expirationDelay;
    }
}
