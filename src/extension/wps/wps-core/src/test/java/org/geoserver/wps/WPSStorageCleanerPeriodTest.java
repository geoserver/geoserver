/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps;

import static org.junit.Assert.assertEquals;

import java.util.concurrent.TimeUnit;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.springframework.scheduling.concurrent.ScheduledExecutorTask;

public class WPSStorageCleanerPeriodTest extends WPSTestSupport {

    private static final String DELAY_PROPERTY = "org.geoserver.wps.storageCleanerDelay";
    private static final String PERIOD_PROPERTY = "org.geoserver.wps.storageCleanerPeriod";

    /** Sets the system properties before the application context starts */
    @ClassRule
    public static final ExternalResource TIMING = new ExternalResource() {
        @Override
        protected void before() {
            System.setProperty(DELAY_PROPERTY, "45");
            System.setProperty(PERIOD_PROPERTY, "300");
        }

        @Override
        protected void after() {
            System.clearProperty(DELAY_PROPERTY);
            System.clearProperty(PERIOD_PROPERTY);
        }
    };

    @Test
    public void testConfiguredTiming() {
        ScheduledExecutorTask task = applicationContext.getBean("wpsStorageCleanerTask", ScheduledExecutorTask.class);
        assertEquals(TimeUnit.SECONDS, task.getTimeUnit());
        assertEquals(45, task.getDelay());
        assertEquals(300, task.getPeriod());
    }
}
