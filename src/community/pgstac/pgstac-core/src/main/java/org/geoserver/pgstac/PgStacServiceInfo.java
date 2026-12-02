/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.Serializable;
import java.util.List;
import java.util.Map;
import org.geoserver.config.ServiceInfo;

/** Configuration of the PgSTAC STAC service: PostGIS connection, service behaviour and security rules. */
public interface PgStacServiceInfo extends ServiceInfo {

    /** Service level gating STAC transaction endpoints; {@link ServiceLevel#DISABLED} by default. */
    enum ServiceLevel {
        DISABLED,
        TRANSACTIONAL
    }

    /** Same parameter set as {@code DataStoreInfo.getConnectionParameters()} (host, db, user, password, ...). */
    Map<String, Serializable> getConnectionParameters();

    /** See {@link #getConnectionParameters()}. */
    void setConnectionParameters(Map<String, Serializable> connectionParameters);

    /** Hard cap on the {@code limit} sent to every PgSTAC search/collection_search call. */
    int getMaxFeatures();

    /** See {@link #getMaxFeatures()}. */
    void setMaxFeatures(int maxFeatures);

    /** Number of results returned when the request sets no limit. */
    int getDefaultPageSize();

    /** See {@link #getDefaultPageSize()}. */
    void setDefaultPageSize(int defaultPageSize);

    /** Maps to pgstac {@code conf.context}: {@code true} sends {@code "off"}, {@code false} sends {@code "counted"}. */
    boolean isSkipNumberMatched();

    /** See {@link #isSkipNumberMatched()}. */
    void setSkipNumberMatched(boolean skipNumberMatched);

    /** When {@code true}, items are hydrated in GeoServer instead of in the database (see facade hydration). */
    boolean isUseApiHydrate();

    /** See {@link #isUseApiHydrate()}. */
    void setUseApiHydrate(boolean useApiHydrate);

    /** Seconds a PgSTAC call can run before the database cancels it, 0 for no limit. */
    int getStatementTimeout();

    /** See {@link #getStatementTimeout()}. */
    void setStatementTimeout(int statementTimeout);

    /**
     * Gates STAC transaction endpoints; when {@link ServiceLevel#TRANSACTIONAL}, mutations require an administrator.
     */
    ServiceLevel getServiceLevel();

    /** See {@link #getServiceLevel()}. */
    void setServiceLevel(ServiceLevel serviceLevel);

    /** Collection visibility rules, all applied together (see {@link AccessRule}); also hide the collection items. */
    List<AccessRule> getCollectionAccessRules();

    /** See {@link #getCollectionAccessRules()}. */
    void setCollectionAccessRules(List<AccessRule> collectionAccessRules);

    /** Item visibility rules, each scoped to one collection and all applied together (see {@link AccessRule}). */
    List<AccessRule> getItemAccessRules();

    /** See {@link #getItemAccessRules()}. */
    void setItemAccessRules(List<AccessRule> itemAccessRules);
}
