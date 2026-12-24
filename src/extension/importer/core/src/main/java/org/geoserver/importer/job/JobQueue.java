/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.importer.job;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.apache.commons.io.FileUtils;
import org.geoserver.importer.ImportContext;
import org.geoserver.importer.Importer;
import org.geoserver.platform.GeoServerExtensions;
import org.geotools.util.logging.Logging;

public class JobQueue {

    static Logger LOGGER = Logging.getLogger(JobQueue.class);

    /** job id counter */
    AtomicLong counter = new AtomicLong();

    /** recent jobs */
    ConcurrentHashMap<Long, Task<?>> jobs = new ConcurrentHashMap<>();

    /** job runner */
    ThreadPoolExecutor pool =
            new ThreadPoolExecutor(0, Integer.MAX_VALUE, 60L, TimeUnit.SECONDS, new SynchronousQueue<>()) {
                @Override
                protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
                    if (callable instanceof Job) {
                        return new Task<>((Job<T>) callable);
                    }
                    return super.newTaskFor(callable);
                }

                @Override
                protected void beforeExecute(Thread t, Runnable r) {
                    if (t != null && r instanceof Task task) {
                        task.started();
                    }
                }

                @Override
                protected void afterExecute(Runnable r, Throwable t) {
                    if (t != null && r instanceof Task task) {
                        task.setError(t);
                    }
                }
            };

    /** Time between two runs of the job cleaner. Tests shorten it. */
    static long cleanerPeriodMillis = 60_000;

    /** job cleaner */
    ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor();

    {
        cleaner.scheduleAtFixedRate(
                () -> {
                    // The scheduler cancels all the following runs when this task throws
                    try {
                        removeCompletedJobs();
                        deleteMarkedFolders();
                    } catch (Exception e) {
                        LOGGER.log(Level.WARNING, e, () -> "Failed to clean up the importer jobs and upload folders");
                    }
                },
                cleanerPeriodMillis,
                cleanerPeriodMillis,
                TimeUnit.MILLISECONDS);
    }

    /** Removes the jobs whose import is complete and has no layer left. */
    private void removeCompletedJobs() {
        List<Long> toremove = new ArrayList<>();
        for (Map.Entry<Long, Task<?>> e : jobs.entrySet()) {
            if (e.getValue().isCancelled()
                    || (e.getValue()
                            .isDone() /* AF: This condition is never verified ?!? && e.getValue().isRecieved() */)) {
                try {
                    ImportContext context = (ImportContext) e.getValue().get();

                    if (context.getState() == ImportContext.State.COMPLETE && context.isEmpty()) {
                        context.unlockUploadFolder(context.getUploadDirectory());
                        toremove.add(e.getKey());
                    }
                } catch (Exception ex) {
                    LOGGER.log(Level.INFO, ex.getMessage(), ex);
                }
            }
        }
        for (Long l : toremove) {
            jobs.remove(l);
        }
    }

    /** Deletes the folders of the upload root that are marked for cleaning. */
    void deleteMarkedFolders() {
        final Importer importer = GeoServerExtensions.bean(Importer.class);
        File[] files = importer.getUploadRoot().listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory() && new File(f, ".clean-me").exists()) {
                    try {
                        FileUtils.deleteDirectory(f);
                    } catch (Exception e) {
                        // The other job queue, or another node, can delete the same folder first
                        if (f.exists()) {
                            LOGGER.log(Level.WARNING, "Failed to delete the importer upload folder " + f, e);
                        }
                    }
                }
            }
        }
    }

    public Long submit(Job<?> task) {
        Long jobid = counter.getAndIncrement();
        Task t = (Task) pool.submit(task);
        t.setId(jobid);

        jobs.put(jobid, t);
        return jobid;
    }

    public Task<?> getTask(Long jobid) {
        Task<?> t = jobs.get(jobid);
        t.recieve();
        return t;
    }

    public List<Task<?>> getTasks() {
        return new ArrayList<>(jobs.values());
    }

    public void shutdown() {
        cleaner.shutdownNow();
        pool.shutdownNow();
    }

    public void setMaximumPoolSize(int maximumPoolSize) {
        pool.setMaximumPoolSize(maximumPoolSize);
    }

    public int getMaximumPoolSize() {
        return pool.getMaximumPoolSize();
    }
}
