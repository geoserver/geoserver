/* (c) 2017 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rest.catalog;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.rest.RestBaseController;
import org.geoserver.security.RESTfulDefinitionSource;
import org.geoserver.security.impl.RESTAccessRuleDAO;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Integration test for {@link org.geoserver.rest.IndexController}, verifying that all restconfig endpoints show up in
 * the index
 */
public class IndexControllerTest extends CatalogRESTTestSupport {
    @Test
    public void testGetAsHTML() throws Exception {
        // TODO: Add more endpoints as they are added;
        List<String> linksToFind = new ArrayList<>(Arrays.asList("layers", "layergroups", "styles", "workspaces"));

        List<String> invalidLinks = Arrays.asList("reset", "reload");

        Document dom = getAsDOM(RestBaseController.ROOT_PATH);
        print(dom);

        NodeList links = xp.getMatchingNodes("//li/a", dom);

        for (int i = 0; i < links.getLength(); i++) {
            Element link = (Element) links.item(i);
            String linkText = link.getTextContent();
            linksToFind.remove(linkText);
            assertFalse("Index should only contain GET endpoints. Found: " + linkText, invalidLinks.contains(linkText));
        }
        assertEquals("Could not find the following links in index: " + linksToFind.toString(), 0, linksToFind.size());
    }

    @Test
    public void testGetFilteredByRestProperties() throws Exception {
        RESTAccessRuleDAO dao = RESTAccessRuleDAO.get();
        try {
            setRules(
                    dao,
                    "/rest:GET,HEAD=ROLE_AUTHENTICATED",
                    "/rest/workspaces:GET,HEAD=ROLE_AUTHENTICATED",
                    "/rest/workspaces/**:GET,HEAD,POST,PUT,DELETE=ROLE_AUTHENTICATED",
                    "/**:GET,HEAD,OPTIONS=ROLE_ADMINISTRATOR",
                    "/**:POST,DELETE,PUT=ROLE_ADMINISTRATOR");

            login("sf", "sf", "ROLE_AUTHENTICATED", "ROLE_SF_ADMIN");
            String index = getAsString(RestBaseController.ROOT_PATH);
            assertThat(index, containsString(">workspaces<"));
            assertThat(index, not(containsString(">styles<")));
            assertThat(index, not(containsString(">settings<")));
        } finally {
            setRules(dao, "/**:GET,HEAD,OPTIONS=ROLE_ADMINISTRATOR", "/**:POST,DELETE,PUT=ROLE_ADMINISTRATOR");
        }
    }

    private void setRules(RESTAccessRuleDAO dao, String... rules) throws Exception {
        dao.clear();
        for (String rule : rules) {
            dao.addRule(rule);
        }
        dao.storeRules();
        GeoServerExtensions.bean(RESTfulDefinitionSource.class).reload();
    }
}
