/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.ows;

import static org.junit.Assert.assertEquals;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class QuickTemplateTest {

    private static final String TEMPLATE = "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver";

    @Test
    public void testReplaceVariables() {
        assertEquals(
                "https://gs.example.org/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, variables("https", "gs.example.org")));
    }

    @Test
    public void testVariableNamesAreCaseInsensitive() {
        assertEquals(
                "https://gs.example.org/geoserver",
                QuickTemplate.replaceVariables(
                        "${x-forwarded-PROTO}://${X-FORWARDED-host}/geoserver", variables("https", "gs.example.org")));
    }

    @Test
    public void testEveryOccurrenceIsReplaced() {
        Map<String, String> variables = Map.of("${a}", "1");
        assertEquals("1-1-1", QuickTemplate.replaceVariables("${a}-${a}-${a}", variables));
        assertEquals("111", QuickTemplate.replaceVariables("${a}${a}${a}", variables));
    }

    @Test
    public void testMissingVariableIsLeftInPlace() {
        assertEquals(
                "https://${x-forwarded-host}/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, Map.of("${X-Forwarded-Proto}", "https")));
    }

    /** A value is written as it is, and is not read again as a template: it may hold anything. */
    @Test(timeout = 10000)
    public void testValueHoldingItsOwnVariable() {
        assertEquals(
                "https://${x-forwarded-host}/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, variables("https", "${x-forwarded-host}")));
        assertEquals(
                "https://${x-forwarded-host}a/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, variables("https", "${x-forwarded-host}a")));
        assertEquals(
                "https://a${x-forwarded-host}/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, variables("https", "a${x-forwarded-host}")));
        assertEquals(
                "https://${x-forwarded-host}${x-forwarded-host}/geoserver",
                QuickTemplate.replaceVariables(TEMPLATE, variables("https", "${x-forwarded-host}${x-forwarded-host}")));
        // every occurrence gets the value once
        assertEquals("${a}b ${a}b", QuickTemplate.replaceVariables("${a} ${a}", Map.of("${a}", "${a}b")));
    }

    /** The end of a value and what follows it in the template do not make up a variable to replace. */
    @Test(timeout = 10000)
    public void testValueIsNotJoinedWithTheTemplate() {
        assertEquals("${a}", QuickTemplate.replaceVariables("${a}a}", Map.of("${a}", "${")));
        assertEquals("${a}", QuickTemplate.replaceVariables("${${a}", Map.of("${a}", "a}")));
    }

    private static Map<String, String> variables(String proto, String host) {
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("${X-Forwarded-Proto}", proto);
        variables.put("${X-Forwarded-Host}", host);
        return variables;
    }
}
