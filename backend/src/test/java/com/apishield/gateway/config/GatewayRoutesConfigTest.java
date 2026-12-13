package com.apishield.gateway.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.List;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GatewayRoutesConfigTest {

    @Test
    void buildsMergedTrustManagerFactoryWithPemFileAndMissingPaths(@TempDir Path tempDir) throws Exception {
        TrustManagerFactory defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        defaultTmf.init((KeyStore) null);
        X509Certificate sampleCert = null;
        for (TrustManager tm : defaultTmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager x509Tm && x509Tm.getAcceptedIssuers().length > 0) {
                sampleCert = x509Tm.getAcceptedIssuers()[0];
                break;
            }
        }
        assertNotNull(sampleCert);

        String pem = "-----BEGIN CERTIFICATE-----\n"
            + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(sampleCert.getEncoded())
            + "\n-----END CERTIFICATE-----\n";
        Path pemFile = tempDir.resolve("extra-ca.pem");
        Files.writeString(pemFile, pem, StandardCharsets.US_ASCII);

        Path missingFile = tempDir.resolve("missing-ca.pem");
        TrustManagerFactory merged = assertDoesNotThrow(() ->
            GatewayRoutesConfig.buildMergedTrustManagerFactory(List.of(pemFile, missingFile)));
        assertNotNull(merged);
        assertTrue(merged.getTrustManagers().length > 0);
    }

    @Test
    void buildsUpstreamCaHttpClientCustomizerCleanly() {
        GatewayRoutesConfig config = new GatewayRoutesConfig();
        assertNotNull(config.upstreamCaHttpClientCustomizer());
    }
}
