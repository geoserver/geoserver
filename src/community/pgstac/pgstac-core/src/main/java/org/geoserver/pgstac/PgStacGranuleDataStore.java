/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.geoserver.pgstac.PgStacFilters.toCQL2Json;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import org.geotools.api.data.FeatureReader;
import org.geotools.api.data.Query;
import org.geotools.api.feature.FeatureVisitor;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.feature.simple.SimpleFeatureType;
import org.geotools.api.feature.type.Name;
import org.geotools.api.filter.And;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.api.filter.expression.Expression;
import org.geotools.api.filter.expression.PropertyName;
import org.geotools.api.filter.sort.SortBy;
import org.geotools.api.filter.sort.SortOrder;
import org.geotools.data.DataUtilities;
import org.geotools.data.FilteringFeatureReader;
import org.geotools.data.geojson.GeoJSONReader;
import org.geotools.data.store.ContentDataStore;
import org.geotools.data.store.ContentEntry;
import org.geotools.data.store.ContentFeatureSource;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.feature.NameImpl;
import org.geotools.feature.simple.SimpleFeatureBuilder;
import org.geotools.feature.simple.SimpleFeatureTypeBuilder;
import org.geotools.feature.visitor.FeatureAttributeVisitor;
import org.geotools.feature.visitor.MaxVisitor;
import org.geotools.feature.visitor.MinVisitor;
import org.geotools.feature.visitor.NearestVisitor;
import org.geotools.filter.visitor.DuplicatingFilterVisitor;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.locationtech.jts.geom.Geometry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exposes the items of each PgSTAC collection as image mosaic granules, one feature type per collection plus one per
 * band of its separate-band layers.
 */
public class PgStacGranuleDataStore extends ContentDataStore {

    /** Attribute holding the path or URL of the granule file. */
    public static final String LOCATION = "location";

    /** Attribute holding the CRS code of the granule file, for mosaics of granules in different CRSs. */
    public static final String CRS = "crs";

    /** Attribute holding the item date, or the start of its time range. */
    public static final String DATETIME = "datetime";

    /** Attribute holding the end of the item time range, its date when it has none. */
    public static final String END_DATETIME = "end_datetime";

    /** Separates collection and band in the type names of separate-band layer bands. */
    public static final String BAND_SEPARATOR = "__";

    private static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    // few round trips, while a page stays small in memory
    private static final int PAGE_SIZE = 500;

    private final PgStacFacade facade;

    private final int pageSize;

    /** A store reading every collection and item through {@code facade}. */
    public PgStacGranuleDataStore(PgStacFacade facade) {
        this(facade, PAGE_SIZE);
    }

    PgStacGranuleDataStore(PgStacFacade facade, int pageSize) {
        this.facade = facade;
        this.pageSize = pageSize;
    }

    @Override
    protected List<Name> createTypeNames() throws IOException {
        List<Name> names = new ArrayList<>();
        for (JsonNode collection :
                facade.collectionSearch(SearchRequest.allIds()).collections()) {
            String id = collection.path("id").asString();
            names.add(new NameImpl(namespaceURI, id));
            for (String band : bandAssetKeys(id).keySet()) {
                names.add(new NameImpl(namespaceURI, id + BAND_SEPARATOR + band));
            }
        }
        return names;
    }

    @Override
    protected ContentFeatureSource createFeatureSource(ContentEntry entry) throws IOException {
        String typeName = entry.getTypeName();
        int separator = typeName.lastIndexOf(BAND_SEPARATOR);
        if (separator > 0) {
            String collection = typeName.substring(0, separator);
            String band = typeName.substring(separator + BAND_SEPARATOR.length());
            String assetKey = bandAssetKeys(collection).get(band);
            // without such a band, a collection id holding the separator
            if (assetKey != null) {
                return new GranuleSource(entry, facade, pageSize, collection, new Band(band, assetKey));
            }
        }
        return new GranuleSource(entry, facade, pageSize, typeName, null);
    }

    /** The bands of the separate-band layers of the collection, each with the key of its asset. */
    private Map<String, String> bandAssetKeys(String collectionId) throws IOException {
        Map<String, String> keys = new LinkedHashMap<>();
        ObjectNode metadata = facade.getCollectionPrivate(collectionId);
        if (metadata == null) return keys;
        for (JsonNode layer : metadata.path(CollectionLayers.GEOSERVER).path(CollectionLayers.LAYERS)) {
            if (!layer.path("separateBands").asBoolean()) continue;
            for (JsonNode band : layer.path("bands")) {
                String name = band.asString();
                keys.putIfAbsent(name, layer.path("bandAssetKeys").path(name).asString(name));
            }
        }
        return keys;
    }

    /** A band of a separate-band layer, read from its own asset. */
    record Band(String name, String assetKey) {}

    /**
     * The granules of one collection, or of one band of it; the filter parts and sorting PgSTAC can run go to PgSTAC,
     * GeoTools applies the rest and the limits in memory.
     */
    static class GranuleSource extends ContentFeatureSource {

        // granule attributes PgSTAC can filter on, with their STAC names
        private static final Map<String, String> STAC_NAMES =
                Map.of("geometry", "geometry", "item_id", "id", "datetime", "datetime", "end_datetime", "end_datetime");

        private static final Set<String> SORTABLE = Set.of("item_id", "datetime", "end_datetime");

        // what the granules are built from, a fraction of a full item
        private static final List<String> FIELDS = List.of(
                "id",
                "geometry",
                "properties.datetime",
                "properties.start_datetime",
                "properties.end_datetime",
                "properties.proj:code",
                "properties.proj:epsg",
                "assets");

        private final PgStacFacade facade;

        private final int pageSize;

        private final String collection;

        // null for the whole collection
        private final Band band;

        GranuleSource(ContentEntry entry, PgStacFacade facade, int pageSize, String collection, Band band) {
            super(entry, Query.ALL);
            this.facade = facade;
            this.pageSize = pageSize;
            this.collection = collection;
            this.band = band;
        }

        @Override
        protected SimpleFeatureType buildFeatureType() {
            SimpleFeatureTypeBuilder builder = new SimpleFeatureTypeBuilder();
            builder.setName(entry.getName());
            builder.add("geometry", Geometry.class, DefaultGeographicCRS.WGS84);
            builder.add("item_id", String.class);
            builder.add(DATETIME, Date.class);
            builder.add(END_DATETIME, Date.class);
            builder.add(LOCATION, String.class);
            builder.add(CRS, String.class);
            return builder.buildFeatureType();
        }

        @Override
        protected ReferencedEnvelope getBoundsInternal(Query query) throws IOException {
            // the extent of a filtered query would need every item, null tells the caller it is not known
            if (query.getFilter() != Filter.INCLUDE) return null;
            ObjectNode stac = facade.getCollection(collection);
            if (stac == null) return null;
            // a 3D bbox has the minimum z after the minimum y
            JsonNode bbox = stac.path("extent").path("spatial").path("bbox").path(0);
            int half = bbox.size() / 2;
            // ImageMosaic needs bounds: the world when there is no bbox
            if (half < 2) return new ReferencedEnvelope(-180, 180, -90, 90, DefaultGeographicCRS.WGS84);
            double minY = bbox.path(1).asDouble();
            double maxY = bbox.path(half + 1).asDouble();
            // across the antimeridian STAC has minx > maxx, see RFC 7946 section 5.2
            double minX = bbox.path(0).asDouble();
            double maxX = bbox.path(half).asDouble();
            if (minX > maxX) return new ReferencedEnvelope(-180, 180, minY, maxY, DefaultGeographicCRS.WGS84);
            return new ReferencedEnvelope(minX, maxX, minY, maxY, DefaultGeographicCRS.WGS84);
        }

        /**
         * The granules PgSTAC counts, -1 when part of the filter must run in memory, or for a band, as items lacking
         * its asset have no granule.
         */
        @Override
        protected int getCountInternal(Query query) throws IOException {
            List<Filter> local = new ArrayList<>();
            SearchRequest request = search(query.getFilter(), local);
            if (!local.isEmpty() || band != null) return -1;
            // an exact count, run in SQL by PgSTAC and kept for its stats TTL
            request.limit(0).context("on");
            return facade.search(request).numberMatched();
        }

        @Override
        protected boolean canFilter(Query query) {
            return true;
        }

        @Override
        protected boolean canSort(Query query) {
            for (SortBy sort : sortBy(query)) {
                PropertyName property = sort.getPropertyName();
                if (property == null || !SORTABLE.contains(property.getPropertyName())) return false;
            }
            return true;
        }

        private static SortBy[] sortBy(Query query) {
            return query.getSortBy() == null ? new SortBy[0] : query.getSortBy();
        }

        /** Min, max and nearest of the sortable attributes, from the first granules of sorted PgSTAC searches. */
        @Override
        protected boolean handleVisitor(Query query, FeatureVisitor visitor) throws IOException {
            String attribute = sortableAttribute(visitor);
            if (attribute == null) return false;
            if (visitor instanceof NearestVisitor nearest) {
                // the closest below and the closest above, the visitor keeps the nearer one
                PropertyName property = FF.property(attribute);
                Filter below = FF.lessOrEqual(property, FF.literal(nearest.getValueToMatch()));
                Filter above = FF.greaterOrEqual(property, FF.literal(nearest.getValueToMatch()));
                visitFirst(query, below, attribute, SortOrder.DESCENDING, visitor);
                visitFirst(query, above, attribute, SortOrder.ASCENDING, visitor);
                return true;
            }
            SortOrder order = visitor instanceof MinVisitor ? SortOrder.ASCENDING : SortOrder.DESCENDING;
            visitFirst(query, Filter.INCLUDE, attribute, order, visitor);
            return true;
        }

        /** Visits the first granule matching both the query and {@code filter}, sorted on the attribute. */
        private void visitFirst(Query query, Filter filter, String attribute, SortOrder order, FeatureVisitor visitor)
                throws IOException {
            Query sorted = new Query(query);
            if (filter != Filter.INCLUDE) sorted.setFilter(conjunction(query.getFilter(), filter));
            sorted.setSortBy(FF.sort(attribute, order));
            // a few for a band, as items lacking its asset are skipped
            try (FeatureReader<SimpleFeatureType, SimpleFeature> reader = reader(sorted, band == null ? 1 : 10)) {
                if (reader.hasNext()) visitor.visit(reader.next());
            }
        }

        /** A single AND of the parts, so that each of them can go to PgSTAC on its own. */
        private static Filter conjunction(Filter filter, Filter part) {
            List<Filter> parts = new ArrayList<>(conjuncts(filter));
            parts.add(part);
            return parts.size() == 1 ? part : FF.and(parts);
        }

        /** The sortable attribute a min, max or nearest visitor aggregates, null for any other visitor. */
        private static String sortableAttribute(FeatureVisitor visitor) {
            boolean extreme = visitor instanceof MinVisitor || visitor instanceof MaxVisitor;
            if (!extreme && !(visitor instanceof NearestVisitor)) return null;
            Expression expression =
                    ((FeatureAttributeVisitor) visitor).getExpressions().get(0);
            if (!(expression instanceof PropertyName property)) return null;
            return SORTABLE.contains(property.getPropertyName()) ? property.getPropertyName() : null;
        }

        @Override
        protected FeatureReader<SimpleFeatureType, SimpleFeature> getReaderInternal(Query query) throws IOException {
            // GeoTools stops at maxFeatures, a bigger page would fetch items it drops
            return reader(query, Math.min(pageSize, query.getMaxFeatures()));
        }

        /** The granules of the query, in PgSTAC pages of {@code limit} when PgSTAC runs the whole filter. */
        private FeatureReader<SimpleFeatureType, SimpleFeature> reader(Query query, int limit) throws IOException {
            List<Filter> local = new ArrayList<>();
            SearchRequest request = search(query.getFilter(), local).include(FIELDS);
            // with filtering left, small pages would mean a round trip per item
            request.limit(local.isEmpty() ? limit : pageSize);
            // otherwise GeoTools sorts what PgSTAC returns
            if (canSort(query)) addSortBy(request, sortBy(query));
            GranuleReader reader = new GranuleReader(facade, getSchema(), request, band);
            // items without the band asset have no granule for it; few, so not worth full pages
            if (band != null) local.add(FF.not(FF.isNull(FF.property(LOCATION))));
            return local.isEmpty() ? reader : new FilteringFeatureReader<>(reader, FF.and(local));
        }

        /**
         * A PgSTAC search of the collection running what it can of {@code filter}, adding the rest to {@code local}.
         */
        private SearchRequest search(Filter filter, List<Filter> local) throws PgStacException {
            SearchRequest request = new SearchRequest().collections(List.of(collection));
            // pushing part of an AND to PgSTAC is safe, the parts left are applied to what it returns
            for (Filter part : conjuncts(filter)) {
                ObjectNode cql2 = toPgStac(part);
                if (cql2 == null) local.add(part);
                request.and(cql2);
            }
            return request;
        }

        private static void addSortBy(SearchRequest request, SortBy[] sortBy) {
            for (SortBy sort : sortBy) {
                String field = STAC_NAMES.get(sort.getPropertyName().getPropertyName());
                request.sortBy(field, sort.getSortOrder() == SortOrder.ASCENDING);
            }
        }

        private static List<Filter> conjuncts(Filter filter) {
            if (filter == Filter.INCLUDE) return List.of();
            return filter instanceof And conjunction ? conjunction.getChildren() : List.of(filter);
        }

        /** The CQL2 JSON of a filter PgSTAC can run on its own, or null when it must be applied in memory. */
        private static ObjectNode toPgStac(Filter filter) {
            if (!STAC_NAMES.keySet().containsAll(Arrays.asList(DataUtilities.attributeNames(filter)))) return null;
            try {
                return toCQL2Json((Filter) filter.accept(new StacNames(), null));
            } catch (PgStacException e) {
                return null;
            }
        }
    }

    /** Copies a filter with the granule attributes renamed to their STAC names. */
    private static class StacNames extends DuplicatingFilterVisitor {

        @Override
        public Object visit(PropertyName expression, Object extraData) {
            String name = GranuleSource.STAC_NAMES.get(expression.getPropertyName());
            return getFactory(extraData).property(name, expression.getNamespaceContext());
        }
    }

    /** Reads the items of a collection, fetching the next PgSTAC page only when the current one is used up. */
    static class GranuleReader implements FeatureReader<SimpleFeatureType, SimpleFeature> {

        private final PgStacFacade facade;

        private final SimpleFeatureBuilder builder;

        private final SearchRequest request;

        private final Band band;

        private Iterator<JsonNode> items = Collections.emptyIterator();

        // empty before the first page, null after the last one
        private String token = "";

        GranuleReader(PgStacFacade facade, SimpleFeatureType type, SearchRequest request, Band band) {
            this.facade = facade;
            this.builder = new SimpleFeatureBuilder(type);
            this.request = request;
            this.band = band;
        }

        @Override
        public SimpleFeatureType getFeatureType() {
            return builder.getFeatureType();
        }

        @Override
        public boolean hasNext() throws IOException {
            while (!items.hasNext() && token != null) nextPage();
            return items.hasNext();
        }

        private void nextPage() throws IOException {
            // a copy, as the secured facade adds the access rules to the request it gets
            SearchRequest pageRequest = request.copy();
            if (!token.isEmpty()) pageRequest.token(token);
            SearchPage page = facade.search(pageRequest);
            items = page.features().iterator();
            token = page.token("next");
        }

        @Override
        public SimpleFeature next() throws IOException {
            if (!hasNext()) throw new NoSuchElementException();
            JsonNode item = items.next();
            JsonNode properties = item.path("properties");
            // a null datetime means the item has a start and end instead; an instant ends when it starts, as in the
            // PgSTAC columns the sorting runs on
            JsonNode datetime = properties.path("datetime");
            JsonNode start = datetime.isString() ? datetime : properties.path("start_datetime");
            JsonNode end = properties.path("end_datetime");
            builder.set(
                    "geometry",
                    GeoJSONReader.parseGeometry(item.path("geometry").toString()));
            builder.set("item_id", item.path("id").asString());
            builder.set(DATETIME, date(start));
            builder.set(END_DATETIME, date(end.isString() ? end : start));
            StacItem stac = new StacItem((ObjectNode) item);
            builder.set(LOCATION, band == null ? stac.location() : stac.location(band.assetKey(), band.name()));
            builder.set(CRS, crs(properties));
            return builder.buildFeature(item.path("id").asString());
        }

        /** {@code proj:code}, else {@code EPSG:<proj:epsg>} as projection extension 1.x items have, else null. */
        private static String crs(JsonNode properties) {
            JsonNode code = properties.path("proj:code");
            if (code.isString()) return code.asString();
            JsonNode epsg = properties.path("proj:epsg");
            return epsg.isNumber() ? "EPSG:" + epsg.asInt() : null;
        }

        private static Date date(JsonNode value) {
            return value.isString()
                    ? Date.from(OffsetDateTime.parse(value.asString()).toInstant())
                    : null;
        }

        @Override
        public void close() {
            // the pages are plain JSON already read, nothing to release
        }
    }
}
