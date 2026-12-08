/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogFacade;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.Predicates;
import org.geoserver.catalog.PublishedInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.catalog.util.CloseableIterator;

/**
 * Finds the parallel versions, in other languages, of a layer or layer group whose name ends in a BCP 47 language tag:
 * {@code roads-fr} has {@code roads-en}, {@code roads-fr-CA}, {@code roads-zh-Hant}... in the same workspace. The
 * un-suffixed {@code roads}, if any, is not one of them.
 */
class MapMLLanguageAlternates {

    /** A BCP 47 language[-script][-region] tag, e.g. fr, fr-CA, zh-Hant-TW, es-419 */
    private static final Pattern TAG =
            Pattern.compile("([a-z]{2,3})(?:-([a-z]{4}))?(?:-([a-z]{2}|[0-9]{3}))?", Pattern.CASE_INSENSITIVE);

    /** A layer or layer group in another language */
    record Alternate(PublishedInfo published, String lang) {}

    /** The language of a layer or layer group and its parallel versions in other languages */
    record Languages(String lang, List<Alternate> alternates) {}

    private record Split(String base, String lang) {}

    private MapMLLanguageAlternates() {}

    /** @return the normalized language tag (fr-CA, zh-Hant), or null if the suffix of a name isn't one */
    static String languageTag(String suffix) {
        Matcher m = TAG.matcher(suffix);
        if (!m.matches()) return null;
        StringBuilder tag = new StringBuilder(m.group(1).toLowerCase(Locale.ROOT));
        if (m.group(2) != null) {
            tag.append('-')
                    .append(m.group(2).substring(0, 1).toUpperCase(Locale.ROOT))
                    .append(m.group(2).substring(1).toLowerCase(Locale.ROOT));
        }
        if (m.group(3) != null) tag.append('-').append(m.group(3).toUpperCase(Locale.ROOT));
        return tag.toString();
    }

    /** The ways a name splits into a base name and a language tag, the shortest base first */
    private static List<Split> splits(String name) {
        List<Split> splits = new ArrayList<>();
        for (int i = name.indexOf('-'); i > 0; i = name.indexOf('-', i + 1)) {
            String lang = languageTag(name.substring(i + 1));
            if (lang != null) splits.add(new Split(name.substring(0, i), lang));
        }
        return splits;
    }

    /**
     * Finds the enabled, advertised layers and layer groups in the same workspace as {@code current} (global layer
     * groups for a global layer group), named as {@code current} but for their language tag. Of a name that splits into
     * a base name and a language tag in more than one way, the shortest base name with alternates is used: from
     * {@code roads-fr-CA}, {@code roads} and fr-CA, if there's {@code roads-en}.
     *
     * @param catalog the catalog to search, which should be secured, so that the user only sees what they may access
     * @param current the layer or layer group
     * @return the languages, or null if {@code current}'s name doesn't end in a language tag or it has no alternates
     */
    static Languages find(Catalog catalog, PublishedInfo current) {
        List<Split> splits = splits(current.getName());
        if (splits.isEmpty()) return null;
        List<PublishedInfo> candidates = candidates(catalog, current);
        for (Split split : splits) {
            Map<String, Alternate> alternates = new LinkedHashMap<>();
            String prefix = split.base() + "-";
            for (PublishedInfo p : candidates) {
                if (p.getId().equals(current.getId()) || !p.getName().startsWith(prefix)) continue;
                String lang = languageTag(p.getName().substring(prefix.length()));
                // two layers in the same language would both be used
                if (lang != null && !lang.equalsIgnoreCase(split.lang())) {
                    alternates.putIfAbsent(lang.toLowerCase(Locale.ROOT), new Alternate(p, lang));
                }
            }
            if (!alternates.isEmpty()) {
                return new Languages(split.lang(), List.copyOf(alternates.values()));
            }
        }
        return null;
    }

    private static List<PublishedInfo> candidates(Catalog catalog, PublishedInfo current) {
        WorkspaceInfo workspace = current instanceof LayerInfo layer
                ? layer.getResource().getStore().getWorkspace()
                : ((LayerGroupInfo) current).getWorkspace();
        List<PublishedInfo> candidates = new ArrayList<>();
        if (workspace != null) {
            try (CloseableIterator<LayerInfo> layers =
                    catalog.list(LayerInfo.class, Predicates.equal("resource.store.workspace.id", workspace.getId()))) {
                layers.forEachRemaining(l -> {
                    if (l.enabled() && l.isAdvertised()) candidates.add(l);
                });
            }
        }
        for (LayerGroupInfo group :
                catalog.getLayerGroupsByWorkspace(workspace != null ? workspace : CatalogFacade.NO_WORKSPACE)) {
            if (group.isEnabled() && group.isAdvertised()) candidates.add(group);
        }
        candidates.sort(Comparator.comparing(PublishedInfo::getName));
        return candidates;
    }
}
