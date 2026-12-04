/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.geoserver.config.impl.ServiceInfoImpl;

/** The {@link PgStacServiceInfo} stored in pgstac.xml. */
public class PgStacServiceInfoImpl extends ServiceInfoImpl implements PgStacServiceInfo {

    private static final int DEFAULT_STATEMENT_TIMEOUT = 60;

    private Map<String, Serializable> connectionParameters = new LinkedHashMap<>();
    private int maxFeatures = 1000;
    private int defaultPageSize = 10;
    private boolean skipNumberMatched;
    private boolean useApiHydrate;
    // boxed, so a configuration file written before it reads as missing rather than 0, no limit
    private Integer statementTimeout = DEFAULT_STATEMENT_TIMEOUT;
    private ServiceLevel serviceLevel = ServiceLevel.DISABLED;
    private List<AccessRule> collectionAccessRules = new ArrayList<>();
    private List<AccessRule> itemAccessRules = new ArrayList<>();

    /** Restores the defaults a configuration file leaves out, as XStream does not run the field initializers. */
    protected Object readResolve() {
        if (connectionParameters == null) connectionParameters = new LinkedHashMap<>();
        if (statementTimeout == null) statementTimeout = DEFAULT_STATEMENT_TIMEOUT;
        if (serviceLevel == null) serviceLevel = ServiceLevel.DISABLED;
        if (collectionAccessRules == null) collectionAccessRules = new ArrayList<>();
        if (itemAccessRules == null) itemAccessRules = new ArrayList<>();
        return this;
    }

    @Override
    public String getType() {
        return "STAC";
    }

    @Override
    public Map<String, Serializable> getConnectionParameters() {
        return connectionParameters;
    }

    @Override
    public void setConnectionParameters(Map<String, Serializable> connectionParameters) {
        this.connectionParameters = connectionParameters;
    }

    @Override
    public int getMaxFeatures() {
        return maxFeatures;
    }

    @Override
    public void setMaxFeatures(int maxFeatures) {
        this.maxFeatures = maxFeatures;
    }

    @Override
    public int getDefaultPageSize() {
        return defaultPageSize;
    }

    @Override
    public void setDefaultPageSize(int defaultPageSize) {
        this.defaultPageSize = defaultPageSize;
    }

    @Override
    public boolean isSkipNumberMatched() {
        return skipNumberMatched;
    }

    @Override
    public void setSkipNumberMatched(boolean skipNumberMatched) {
        this.skipNumberMatched = skipNumberMatched;
    }

    @Override
    public boolean isUseApiHydrate() {
        return useApiHydrate;
    }

    @Override
    public void setUseApiHydrate(boolean useApiHydrate) {
        this.useApiHydrate = useApiHydrate;
    }

    @Override
    public int getStatementTimeout() {
        return statementTimeout;
    }

    @Override
    public void setStatementTimeout(int statementTimeout) {
        this.statementTimeout = statementTimeout;
    }

    @Override
    public ServiceLevel getServiceLevel() {
        return serviceLevel;
    }

    @Override
    public void setServiceLevel(ServiceLevel serviceLevel) {
        this.serviceLevel = serviceLevel;
    }

    @Override
    public List<AccessRule> getCollectionAccessRules() {
        return collectionAccessRules;
    }

    @Override
    public void setCollectionAccessRules(List<AccessRule> collectionAccessRules) {
        this.collectionAccessRules = collectionAccessRules;
    }

    @Override
    public List<AccessRule> getItemAccessRules() {
        return itemAccessRules;
    }

    @Override
    public void setItemAccessRules(List<AccessRule> itemAccessRules) {
        this.itemAccessRules = itemAccessRules;
    }
}
