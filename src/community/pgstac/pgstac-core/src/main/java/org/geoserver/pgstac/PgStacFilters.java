/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.LinkedHashSet;
import java.util.Set;
import org.geotools.api.filter.ExcludeFilter;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.Id;
import org.geotools.api.filter.PropertyIsLike;
import org.geotools.api.filter.expression.Add;
import org.geotools.api.filter.expression.Divide;
import org.geotools.api.filter.expression.Function;
import org.geotools.api.filter.expression.Literal;
import org.geotools.api.filter.expression.Multiply;
import org.geotools.api.filter.expression.Subtract;
import org.geotools.api.filter.spatial.Beyond;
import org.geotools.api.filter.spatial.DWithin;
import org.geotools.api.temporal.Period;
import org.geotools.filter.text.cql2.CQLException;
import org.geotools.filter.text.cqljson.FilterToCQL2Json;
import org.geotools.filter.text.ecql.ECQL;
import org.geotools.filter.visitor.DefaultFilterVisitor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Converts GeoTools filters to CQL2 JSON that PgSTAC can run, rejecting what it cannot run or would run wrongly. */
public class PgStacFilters {

    private static final JsonMapper MAPPER = new JsonMapper();

    private PgStacFilters() {}

    /**
     * Returns the CQL2 JSON for the filter, or {@code null} for {@link Filter#INCLUDE}.
     *
     * @throws PgStacException with status 400 if the filter uses a construct PgSTAC cannot run
     */
    public static ObjectNode toCQL2Json(Filter filter) throws PgStacException {
        if (filter == Filter.INCLUDE) return null;
        UnsupportedFinder finder = new UnsupportedFinder();
        filter.accept(finder, null);
        if (!finder.unsupported.isEmpty()) {
            String constructs = String.join(", ", finder.unsupported);
            throw new PgStacException(
                    400, "Filter not supported by PgSTAC, it uses " + constructs + ": " + ECQL.toCQL(filter));
        }
        ObjectNode json;
        try {
            json = (ObjectNode) filter.accept(new FilterToCQL2Json(MAPPER), MAPPER.createObjectNode());
        } catch (UnsupportedOperationException e) {
            // the converter refuses what CQL2 cannot express, e.g. a nested INCLUDE
            String message = "Filter not supported by PgSTAC, it has no CQL2 equivalent: " + ECQL.toCQL(filter);
            throw new PgStacException(400, message, e);
        }
        unwrapBboxes(json);
        return json;
    }

    /**
     * Replaces the CQL2 {@code {"bbox": [...]}} operands with the bare array, in place: PgSTAC 0.10 reads a spatial
     * operand only as GeoJSON or as a bare array, see {@code spatial_op_query} in pgstac.sql.
     */
    private static void unwrapBboxes(JsonNode node) {
        if (!(node.get("args") instanceof ArrayNode args)) return;
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).has("bbox")) args.set(i, args.get(i).get("bbox"));
            unwrapBboxes(args.get(i));
        }
    }

    /**
     * Checks an access rule filter is ECQL that PgSTAC can run.
     *
     * @throws PgStacException with status 400 naming the filter and the problem
     */
    public static void validateRuleFilter(String cql) throws PgStacException {
        if (cql == null) throw new PgStacException(400, "Access rule without filter");
        Filter filter;
        try {
            filter = ECQL.toFilter(cql);
        } catch (CQLException e) {
            throw new PgStacException(400, "Invalid filter " + cql + ": " + e.getMessage(), e);
        }
        // no filter on its own, yet the service applies a rule as NOT(rule), which CQL2 cannot express for it
        if (filter == Filter.INCLUDE) {
            throw new PgStacException(400, "INCLUDE matches everything, use a collection rule to hide a collection");
        }
        // its messages already end with the filter
        toCQL2Json(filter);
    }

    /**
     * Records each construct PgSTAC cannot run, or that {@link FilterToCQL2Json} would encode with a different meaning.
     */
    private static class UnsupportedFinder extends DefaultFilterVisitor {

        final Set<String> unsupported = new LinkedHashSet<>();

        @Override
        public Object visit(ExcludeFilter filter, Object data) {
            unsupported.add("EXCLUDE");
            return data;
        }

        @Override
        public Object visit(Id filter, Object data) {
            unsupported.add("feature id filters");
            return data;
        }

        @Override
        public Object visit(Function expression, Object data) {
            // PgSTAC implements no CQL2 functions
            unsupported.add("function " + expression.getName());
            return data;
        }

        // PgSTAC 0.10 fails on arithmetic with a database type error, as in "double precision < text"
        @Override
        public Object visit(Add expression, Object data) {
            unsupported.add("arithmetic");
            return super.visit(expression, data);
        }

        @Override
        public Object visit(Subtract expression, Object data) {
            unsupported.add("arithmetic");
            return super.visit(expression, data);
        }

        @Override
        public Object visit(Multiply expression, Object data) {
            unsupported.add("arithmetic");
            return super.visit(expression, data);
        }

        @Override
        public Object visit(Divide expression, Object data) {
            unsupported.add("arithmetic");
            return super.visit(expression, data);
        }

        @Override
        public Object visit(DWithin filter, Object data) {
            // CQL2 has no distance operator, the converter would emit s_within and drop the distance
            unsupported.add("DWITHIN");
            return data;
        }

        @Override
        public Object visit(Beyond filter, Object data) {
            // same as DWITHIN, the converter would emit s_crosses
            unsupported.add("BEYOND");
            return data;
        }

        @Override
        public Object visit(PropertyIsLike filter, Object data) {
            // the converter drops case-insensitivity and copies the pattern as-is, CQL2 wildcards are % and _
            if (!filter.isMatchingCase() || !"%".equals(filter.getWildCard()) || !"_".equals(filter.getSingleChar())) {
                unsupported.add("case-insensitive or non-standard LIKE");
            }
            return super.visit(filter, data);
        }

        @Override
        public Object visit(Literal expression, Object data) {
            // converter bugs: period literals are dropped from the output, whole numbers are truncated to int
            Object value = expression.getValue();
            if (value instanceof Period) {
                unsupported.add("time interval literals");
            } else if (value instanceof Number n && n.doubleValue() % 1 == 0 && isBeyondInt(n.doubleValue())) {
                unsupported.add("integers beyond 32 bits");
            }
            return data;
        }

        private static boolean isBeyondInt(double value) {
            return value > Integer.MAX_VALUE || value < Integer.MIN_VALUE;
        }
    }
}
