/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.stac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertThrows;

import org.geoserver.config.ServiceInfo;
import org.geoserver.ogcapi.APIService;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ApplicationContextException;
import org.springframework.mock.env.MockEnvironment;

public class PgStacServiceCheckTest {

    /**
     * Stands for the OSEO STAC API, which has the PgSTAC defaults. Abstract, or the org.geoserver.pgstac component scan
     * would register it as a service in every test context, as {@link APIService} is a {@code @Component}.
     */
    @APIService(service = "STAC", version = "1.0.0", landingPage = "ogc/stac/v1", serviceClass = ServiceInfo.class)
    abstract static class OtherStac {}

    @Test
    public void testDefaultsClashWithOtherStac() {
        assertThat(failure(new MockEnvironment()), containsString("name STAC is already used by"));
    }

    @Test
    public void testPathClash() {
        MockEnvironment env = new MockEnvironment().withProperty("pgstac.service.name", "PgSTAC");
        String message = failure(env);
        assertThat(message, containsString("path ogc/stac/v1 is already used by"));
        assertThat(message, containsString("pgstac.service.path"));
    }

    @Test
    public void testPathOutsideOgc() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("pgstac.service.name", "PgSTAC")
                .withProperty("pgstac.service.path", "stac/v1");
        assertThat(failure(env), containsString("path stac/v1 does not start with ogc/"));
    }

    @Test
    public void testOverridesAccepted() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("pgstac.service.name", "PgSTAC")
                .withProperty("pgstac.service.path", "/ogc/pgstac/v1/");
        check(env);
    }

    private static String failure(MockEnvironment env) {
        return assertThrows(ApplicationContextException.class, () -> check(env)).getMessage();
    }

    private static void check(MockEnvironment env) {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerBeanDefinition("pgstac", new RootBeanDefinition(PgStacService.class));
        beanFactory.registerBeanDefinition("other", new RootBeanDefinition(OtherStac.class));
        PgStacServiceCheck check = new PgStacServiceCheck();
        check.setEnvironment(env);
        check.postProcessBeanFactory(beanFactory);
    }
}
