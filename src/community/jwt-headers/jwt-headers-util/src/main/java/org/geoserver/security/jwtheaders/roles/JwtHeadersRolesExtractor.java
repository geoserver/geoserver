/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.security.jwtheaders.roles;

import com.nimbusds.jose.JWSObject;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minidev.json.JSONArray;
import org.geoserver.security.jwtheaders.JwtConfiguration;
import org.geoserver.security.jwtheaders.username.JwtHeaderUserNameExtractor;

/**
 * Extracts roles from the header value (JWT and JSON). JSON -> use the rolesJsonPath to extract either a string or list
 * of strings from the json. JWT -> convert to a JSON claim-set, then use the rolesJsonPath to extract either a string
 * or list of strings from the json. Will also do RoleConversion (cf RoleConverter).
 */
public class JwtHeadersRolesExtractor {

    JwtConfiguration jwtHeadersConfig;
    RoleConverter roleConverter;

    public JwtHeadersRolesExtractor(JwtConfiguration config) {
        jwtHeadersConfig = config;
        roleConverter = new RoleConverter(config);
    }

    /**
     * do actual conversion (JWT or JSON) given the value in the header.
     *
     * @param headerValue
     * @return
     */
    public Collection<String> getRoles(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }

        headerValue = headerValue.replaceFirst("^Bearer", "");
        headerValue = headerValue.replaceFirst("^bearer", "");
        headerValue = headerValue.trim();

        // JWT - convert JWT to JSON, then extract
        if (jwtHeadersConfig.getJwtHeaderRoleSource().equals(JwtConfiguration.JWTHeaderRoleSource.JWT.toString())) {
            JWSObject jwsObject = null;
            try {
                jwsObject = JWSObject.parse(headerValue);
            } catch (ParseException e) {
                throw new RuntimeException(e);
            }
            Map<String, Object> claims = jwsObject.getPayload().toJSONObject();
            List<String> roleNames =
                    toRoleNames(JwtHeaderUserNameExtractor.getClaim(claims, jwtHeadersConfig.getRolesJsonPath()));
            List<String> roles = this.roleConverter.convert(roleNames);
            return roles;
        }

        // Simple JSON (extract by path)
        if (jwtHeadersConfig.getJwtHeaderRoleSource().equals(JwtConfiguration.JWTHeaderRoleSource.JSON.toString())) {
            List<String> roleNames = toRoleNames(
                    JwtHeaderUserNameExtractor.extractFromJSON(headerValue, jwtHeadersConfig.getRolesJsonPath()));
            List<String> roles = this.roleConverter.convert(roleNames);
            return roles;
        }
        return null;
    }

    /**
     * Extracts the roles from the claims of an already validated token, using the rolesJsonPath, then applies the role
     * conversion. Use this instead of {@link #getRoles(String)} whenever the token was validated, so the roles come
     * from the very token that was checked rather than from a header read again.
     *
     * @param claims claims of the validated token (may be null)
     * @return converted roles, empty if there are none
     */
    public List<String> getRolesFromClaims(Map<String, Object> claims) {
        String rolesPath = jwtHeadersConfig.getRolesJsonPath();
        if (claims == null || rolesPath == null || rolesPath.isBlank()) return new ArrayList<>();
        List<String> roleNames = toRoleNames(JwtHeaderUserNameExtractor.getClaim(claims, rolesPath));
        return this.roleConverter.convert(roleNames);
    }

    /**
     * Converts a roles claim to a list of role names. Also handles a list serialized as a string, e.g. "[groupA,
     * groupB]", as sent by AWS Cognito, whose custom attributes can only be strings. This is kept out of
     * {@link #asStringList(Object)}, which is also used to validate the token audience.
     *
     * @param claim json string or json list-of-string
     * @return role names, null if the claim is neither a string nor a list
     */
    private static List<String> toRoleNames(Object claim) {
        if (claim instanceof String string) {
            String s = string.trim();
            if (s.startsWith("[") && s.endsWith("]")) {
                return Arrays.stream(s.substring(1, s.length() - 1).split(","))
                        .map(String::trim)
                        .filter(x -> !x.isEmpty())
                        .collect(Collectors.toList());
            }
        }
        return asStringList(claim);
    }

    /**
     * handles conversion of either a JSON string or list-of-string (JSONArray) for consistency.
     *
     * @param obj - json string or json list-of-string (JSONArray)
     * @return
     */
    @SuppressWarnings("unchecked")
    public static List<String> asStringList(Object obj) {
        if (obj instanceof String string) {
            return List.of(string);
        }
        if (obj instanceof JSONArray array) {
            return array.stream().map(Object::toString).collect(Collectors.toList());
        }
        if (obj instanceof List list1) {
            return ((List<Object>) list1).stream().map(Object::toString).collect(Collectors.toList());
        }
        return null;
    }
}
