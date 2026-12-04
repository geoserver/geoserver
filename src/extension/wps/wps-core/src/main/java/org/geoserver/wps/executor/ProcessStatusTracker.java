/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.executor;

import java.util.Date;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.geoserver.platform.ExtensionPriority;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.wps.MemoryProcessStatusStore;
import org.geoserver.wps.ProcessEvent;
import org.geoserver.wps.ProcessListener;
import org.geoserver.wps.ProcessStatusStore;
import org.geoserver.wps.WPSException;
import org.geotools.api.data.Query;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.api.filter.Not;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.util.logging.Logging;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

/**
 * A listener that tracks the evolution of process execution and stores it in a {@link ProcessStatusStore}
 *
 * @author Andrea Aime - GeoSolutions
 */
public class ProcessStatusTracker implements ApplicationContextAware, ProcessListener, ExtensionPriority {

    static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    static final Logger LOGGER = Logging.getLogger(ProcessStatusTracker.class);

    ProcessStatusStore store;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        ProcessStatusStore store = GeoServerExtensions.bean(ProcessStatusStore.class, applicationContext);
        if (store == null) {
            store = new MemoryProcessStatusStore();
        }

        this.store = store;
    }

    @Override
    public void submitted(ProcessEvent event) throws WPSException {
        if (store == null) {
            return;
        }

        store.save(event.getStatus());
    }

    /**
     * Custom method that updates the status last updated field without touching anything else, to make sure we let the
     * cluster know the process is still running
     */
    public void touch(String executionId) throws WPSException {
        store.touch(executionId);
    }

    @Override
    public void succeeded(ProcessEvent event) throws WPSException {
        ExecutionStatus newStatus = event.getStatus();
        ExecutionStatus original = store.get(newStatus.getExecutionId());
        // A dismiss or the cleanup of an expired execution removed the status, so do not save it back
        if (original == null) {
            return;
        }
        newStatus.setLastUpdated(new Date());
        store.save(newStatus);

        // update the status in the event to let the process know it has been cancelled
        if (original.getPhase() == ProcessState.DISMISSING) {
            event.getStatus().setPhase(ProcessState.FAILED);
        }
    }

    @Override
    public void dismissing(ProcessEvent event) throws WPSException {
        ExecutionStatus status = event.getStatus();
        status.setLastUpdated(new Date());
        store.save(status);
    }

    @Override
    public void dismissed(ProcessEvent event) throws WPSException {
        ExecutionStatus status = event.getStatus();
        store.remove(status.getExecutionId());
    }

    @Override
    public void failed(ProcessEvent event) {
        ExecutionStatus status = event.getStatus();
        // A dismiss or the cleanup of an expired execution removed the status, so do not save it back
        if (store.get(status.getExecutionId()) == null) {
            return;
        }
        status.setLastUpdated(new Date());
        store.save(status);
    }

    @Override
    public void progress(ProcessEvent event) throws WPSException {
        ExecutionStatus original = store.get(event.getStatus().getExecutionId());
        // A dismiss or the cleanup of an expired execution removes the status, and in both cases the process stops
        if (original == null || original.getPhase() == ProcessState.DISMISSING) {
            if (original == null && event.getStatus().getPhase() != ProcessState.DISMISSING) {
                LOGGER.warning("Stopping execution " + event.getStatus().getExecutionId()
                        + ", as a dismiss or the cleanup of expired executions removed its status");
            }
            event.getStatus().setPhase(ProcessState.DISMISSING);
        } else {
            ExecutionStatus newStatus = event.getStatus();
            newStatus.setLastUpdated(new Date());
            store.save(newStatus);
        }
    }

    public ExecutionStatus getStatus(String executionId) {
        return store.get(executionId);
    }

    /**
     * Removes the statuses not updated since the threshold, whether the execution completed or not. A completed
     * execution is no longer needed once its results expire, and a running execution that nobody updates belongs to a
     * node that stopped, so it will never complete.
     */
    public void cleanExpiredStatuses(long expirationThreshold) {
        Not lastUpdatedNotNull = FF.not(FF.isNull(FF.property("lastUpdated")));
        // a Date literal, as some stores misread a text one
        Filter lastUpdatedExpired = FF.before(FF.property("lastUpdated"), FF.literal(new Date(expirationThreshold)));
        store.remove(FF.and(lastUpdatedNotNull, lastUpdatedExpired));
    }

    /** Returns the ids of the executions that have not completed yet, on any node of the cluster */
    public Set<String> getRunningExecutionIds() {
        Query running = new Query(null, FF.isNull(FF.property("completionTime")));
        return store.list(running).stream().map(ExecutionStatus::getExecutionId).collect(Collectors.toSet());
    }

    public ProcessStatusStore getStore() {
        return store;
    }

    /** Removes the execution status for the given id, and returns its value, if found, or null, if not found */
    public ExecutionStatus remove(String executionId) {
        return store.remove(executionId);
    }

    @Override
    public int getPriority() {
        // we want status tracking to be the last bit in the status tracking chain,
        // to make sure that when a status changes, all other listener has done its job
        return ExtensionPriority.LOWEST;
    }
}
