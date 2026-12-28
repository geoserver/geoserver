/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.security.jwtheaders.token;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import java.util.Map;
import org.geoserver.security.jwtheaders.JwtConfiguration;
import org.geoserver.security.jwtheaders.username.JwtHeaderUserNameExtractorTest;
import org.junit.Test;

/** tests the TokenAudienceValidator class */
public class TokenAudienceValidatorTest {

    /**
     * simple test - the access token has an "azp" claim that is "live-key2". - We test that the token has this value.
     *
     * @throws Exception
     */
    @Test
    public void test_simple() throws Exception {
        JwtConfiguration config = new JwtConfiguration();

        config.setValidateToken(true);
        config.setValidateTokenAudience(true);
        config.setValidateTokenAudienceClaimName("azp");
        config.setValidateTokenAudienceClaimValue("live-key2"); // this is correct

        TokenValidator validator = new TokenValidator(config);

        String token = JwtHeaderUserNameExtractorTest.accessToken;
        validator.validate(token);
    }

    /**
     * simple test - the access token has an "azp" claim that is "live-key2". - We test that the token has a different
     * value (i.e. fail). - We expect an exception
     *
     * @throws Exception
     */
    @Test(expected = Exception.class)
    public void test_simple_fail() throws Exception {
        JwtConfiguration config = new JwtConfiguration();

        config.setValidateToken(true);
        config.setValidateTokenAudience(true);
        config.setValidateTokenAudienceClaimName("azp");
        config.setValidateTokenAudienceClaimValue("ABCD"); // doesnt match

        TokenValidator validator = new TokenValidator(config);

        String token = JwtHeaderUserNameExtractorTest.accessToken;
        validator.validate(token);
    }

    /**
     * An audience that looks like a list serialized as a string is a single value, unlike the roles: it must not match
     */
    @Test
    public void test_bracketed_string_not_split() {
        JwtConfiguration config = new JwtConfiguration();

        config.setValidateTokenAudience(true);
        config.setValidateTokenAudienceClaimName("aud");
        config.setValidateTokenAudienceClaimValue("live-key2");

        JWSObject token = new JWSObject(
                new JWSHeader(JWSAlgorithm.HS256), new Payload(Map.<String, Object>of("aud", "[live-key2, other]")));

        Exception e = assertThrows(Exception.class, () -> new TokenAudienceValidator(config).validate(token));
        assertEquals("token audience didn't match", e.getMessage());
    }
}
