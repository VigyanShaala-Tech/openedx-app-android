package us.zoom.sdkhelper;

import android.util.Log;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.util.Date;

public class JwtUtils {
    private static final String TAG = "JwtUtils";

    public static String createJWTToken(String clientId, String clientSecret) {
        if (clientId == null || clientId.trim().isEmpty() || clientSecret == null || clientSecret.trim().isEmpty()) {
            Log.e(TAG, "Missing Zoom SDK credentials");
            return "";
        }
        try {
            JWSSigner signer = new MACSigner(clientSecret.getBytes(StandardCharsets.UTF_8));

            long nowMillis = System.currentTimeMillis();
            Date now = new Date(nowMillis);
            Date expiry = new Date(nowMillis + 3600L * 1000L * 24L); // 24 hours

            JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                    .claim("appKey", clientId)
                    .claim("sdkKey", clientId)
                    .claim("role", 0) // 0 for join, 1 for start
                    .claim("iat", now.getTime() / 1000L)
                    .claim("exp", expiry.getTime() / 1000L)
                    .claim("tokenExp", expiry.getTime() / 1000L)
                    .build();

            SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (Exception e) {
            Log.e(TAG, "Failed to create JWT token", e);
        }
        return "";
    }
}
