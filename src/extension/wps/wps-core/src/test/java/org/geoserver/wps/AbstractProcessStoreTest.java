/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.geoserver.wps.executor.ExecutionStatus;
import org.geoserver.wps.executor.ProcessState;
import org.geoserver.wps.executor.ProcessStatusTracker;
import org.geotools.api.data.Query;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.api.filter.sort.SortBy;
import org.geotools.api.filter.sort.SortOrder;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.feature.NameImpl;
import org.geotools.filter.text.cql2.CQL;
import org.geotools.filter.text.cql2.CQLException;
import org.geotools.filter.text.ecql.ECQL;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.support.GenericApplicationContext;

/**
 * Base class for status store tests
 *
 * @author Andrea Aime - GeoSolutions
 */
public abstract class AbstractProcessStoreTest {

    static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    static final long MINUTE = 60 * 1000;

    /** Whole seconds, as some databases store timestamps with less than millisecond precision */
    static final Date HOUR_AGO = new Date((System.currentTimeMillis() / 1000 - 3600) * 1000);

    protected ProcessStatusStore store;

    protected ExecutionStatus s1;

    protected ExecutionStatus s2;

    protected ExecutionStatus s3;

    protected ExecutionStatus s4;

    @Before
    public void setup() throws IOException {
        // prepare a few statues
        this.store = buildStore();

        s1 = new ExecutionStatus(new NameImpl("test1"), "abcde1", false);
        s2 = new ExecutionStatus(new NameImpl("test2"), "abcde2", false);
        s2.setException(new Exception());
        s3 = new ExecutionStatus(new NameImpl("test3"), "abcde3", false);
        s3.setPhase(ProcessState.RUNNING);
        s3.setProgress(50f);
        s3.setTask("Having fun");
        s4 = new ExecutionStatus(new NameImpl("test3"), "abcde4", false);
        s4.setPhase(ProcessState.RUNNING);
        s4.setProgress(70f);
        s4.setTask("Fun is almost over");

        fillStore();
    }

    /** Builds the status store for this test */
    protected abstract ProcessStatusStore buildStore() throws IOException;

    /** Puts all the test statuses in the store */
    protected void fillStore() {
        store.save(s1);
        store.save(s2);
        store.save(s3);
        store.save(s4);
    }

    @Test
    public void testFilter() throws CQLException {
        // simple filters
        checkFiltered(store, query("processName = 'test1'"), s1);
        checkFiltered(store, query("phase = 'RUNNING'"), s3, s4);
        checkFiltered(store, query("progress > 30"), s3, s4);
        // force a post filter
        checkFiltered(store, query("strToLowerCase(phase) = 'running'"), s3, s4);
        checkFiltered(store, query("strToLowerCase(phase) = 'running' AND progress > 30"), s3, s4);
    }

    @Test
    public void testPaging() throws CQLException {
        // simple filters with some paging, sometimes odd
        checkFiltered(store, query("processName = 'test1'", 0, 1), s1);
        checkFiltered(store, query("processName = 'test1'", 1, 1));
        checkFiltered(store, query("phase = 'RUNNING'", 0, 1, asc("progress")), s3);
        checkFiltered(store, query("phase = 'RUNNING'", 1, 1, asc("progress")), s4);
        checkFiltered(store, query("phase = 'RUNNING'", 0, 1, desc("progress")), s4);
        checkFiltered(store, query("phase = 'RUNNING'", 1, 1, desc("progress")), s3);

        // force a post filter
        String lowercaseRunning = "strToLowerCase(phase) = 'running'";
        checkFiltered(store, query(lowercaseRunning), s3, s4);
        checkFiltered(store, query(lowercaseRunning, 0, 1, asc("progress")), s3);
        checkFiltered(store, query(lowercaseRunning, 1, 1, asc("progress")), s4);
        checkFiltered(store, query(lowercaseRunning, 0, 1, desc("progress")), s4);
        checkFiltered(store, query(lowercaseRunning, 1, 1, desc("progress")), s3);

        // force a mix of pre and post filter
        String lowercaseRunningProgress = "strToLowerCase(phase) = 'running' AND progress > 30";
        checkFiltered(store, query(lowercaseRunningProgress), s3, s4);
        checkFiltered(store, query(lowercaseRunningProgress), s3, s4);
        checkFiltered(store, query(lowercaseRunningProgress, 0, 1, asc("progress")), s3);
        checkFiltered(store, query(lowercaseRunningProgress, 1, 1, asc("progress")), s4);
        checkFiltered(store, query(lowercaseRunningProgress, 0, 1, desc("progress")), s4);
        checkFiltered(store, query(lowercaseRunningProgress, 1, 1, desc("progress")), s3);
    }

    private SortBy asc(String propertyName) {
        return FF.sort(propertyName, SortOrder.ASCENDING);
    }

    private SortBy desc(String propertyName) {
        return FF.sort(propertyName, SortOrder.DESCENDING);
    }

    protected void checkFiltered(ProcessStatusStore store, Query query, ExecutionStatus... statuses) {
        List<ExecutionStatus> filtered = store.list(query);
        checkContains(filtered, statuses);
    }

    private Query query(String cql) throws CQLException {
        return query(cql, 0, Integer.MAX_VALUE);
    }

    private Query query(String cql, int startIndex, int maxFeatures, SortBy... sortBy) throws CQLException {
        Filter filter = ECQL.toFilter(cql);
        Query query = new Query(null, filter);
        query.setStartIndex(startIndex);
        query.setMaxFeatures(maxFeatures);
        query.setSortBy(sortBy);
        return query;
    }

    private void checkContains(List<ExecutionStatus> filtered, ExecutionStatus... statuses) {
        assertEquals(statuses.length, filtered.size());
        for (ExecutionStatus status : statuses) {
            assertTrue(filtered.contains(status));
        }
    }

    @Test
    public void testDelete() throws CQLException {
        assertEquals(1, store.remove(CQL.toFilter("processName = 'test1'")));
        checkContains(store.list(Query.ALL), s2, s3, s4);
        assertEquals(2, store.remove(CQL.toFilter("progress > 30")));
        checkContains(store.list(Query.ALL), s2);
        assertEquals(1, store.remove(CQL.toFilter("phase = 'FAILED'")));
        checkContains(store.list(Query.ALL));
    }

    @Test
    public void testIsolated() {
        store.remove(Filter.INCLUDE);
        ExecutionStatus status = new ExecutionStatus(new NameImpl("test"), "abcde", false);
        store.save(status);
        List<ExecutionStatus> statuses = store.list(Query.ALL);
        assertEquals(1, statuses.size());
        assertEquals("incorrect status", status, statuses.get(0));
        assertNotSame(status, statuses.get(0));
    }

    @Test
    public void testTouch() {
        s3.setLastUpdated(HOUR_AGO);
        store.save(s3);
        Date beforeTouch = new Date(System.currentTimeMillis() / 1000 * 1000);

        store.touch(s3.getExecutionId());

        ExecutionStatus touched = store.get(s3.getExecutionId());
        assertThat(touched.getLastUpdated(), greaterThanOrEqualTo(beforeTouch));
        assertEquals(ProcessState.RUNNING, touched.getPhase());
        assertEquals(50f, touched.getProgress(), 0f);
        assertEquals("Having fun", touched.getTask());
    }

    /** Touching a completed execution leaves it unchanged, so a heartbeat never revives a finished status */
    @Test
    public void testTouchCompleted() {
        s2.setLastUpdated(HOUR_AGO);
        store.save(s2);

        store.touch(s2.getExecutionId());

        ExecutionStatus untouched = store.get(s2.getExecutionId());
        assertEquals(HOUR_AGO, untouched.getLastUpdated());
        assertEquals(ProcessState.FAILED, untouched.getPhase());
    }

    /** A touch on an execution whose status was removed leaves no status behind */
    @Test
    public void testTouchMissing() {
        store.touch("missing");

        assertNull(store.get("missing"));
    }

    /** The cleanup removes expired statuses in every phase, including the status of an execution that died */
    @Test
    public void testCleanExpiredStatuses() {
        s2.setLastUpdated(HOUR_AGO);
        store.save(s2);
        s3.setLastUpdated(HOUR_AGO);
        store.save(s3);

        trackerOn(store).cleanExpiredStatuses(System.currentTimeMillis() - 5 * MINUTE);

        assertEquals(Set.of("abcde1", "abcde4"), executionIds(store.list(Query.ALL)));
    }

    /** A progress event on an execution whose status was removed stops the execution, and leaves no status behind */
    @Test
    public void testProgressRemovedStatus() {
        ExecutionStatus removed = new ExecutionStatus(new NameImpl("test"), "removed", true);

        trackerOn(store).progress(new ProcessEvent(removed, null));

        assertEquals(ProcessState.DISMISSING, removed.getPhase());
        assertNull(store.get("removed"));
    }

    /** An execution whose status was removed leaves no status behind when it succeeds */
    @Test
    public void testSucceededRemovedStatus() {
        ExecutionStatus removed = new ExecutionStatus(new NameImpl("test"), "removed", true);
        removed.setPhase(ProcessState.SUCCEEDED);

        trackerOn(store).succeeded(new ProcessEvent(removed, null));

        assertNull(store.get("removed"));
    }

    /** A failure reported after the status was removed does not save it back */
    @Test
    public void testFailedRemovedStatus() {
        ExecutionStatus removed = new ExecutionStatus(new NameImpl("test"), "removed", true);
        removed.setPhase(ProcessState.FAILED);

        trackerOn(store).failed(new ProcessEvent(removed, null));

        assertNull(store.get("removed"));
    }

    @Test
    public void testGetRunningExecutionIds() {
        assertEquals(Set.of("abcde1", "abcde3", "abcde4"), trackerOn(store).getRunningExecutionIds());
    }

    private static Set<String> executionIds(List<ExecutionStatus> statuses) {
        return statuses.stream().map(ExecutionStatus::getExecutionId).collect(Collectors.toSet());
    }

    private static ProcessStatusTracker trackerOn(ProcessStatusStore store) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            // prototype scope keeps the store out of the GeoServerExtensions singleton cache, shared by all contexts
            context.registerBean(
                    "statusStore",
                    ProcessStatusStore.class,
                    () -> store,
                    bd -> bd.setScope(BeanDefinition.SCOPE_PROTOTYPE));
            context.refresh();
            ProcessStatusTracker tracker = new ProcessStatusTracker();
            tracker.setApplicationContext(context);
            return tracker;
        }
    }
}
