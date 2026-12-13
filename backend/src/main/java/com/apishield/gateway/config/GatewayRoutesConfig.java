package com.apishield.gateway.config;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayRoutesConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayRoutesConfig.class);

    private static final List<String> CA_ENV_VARS = List.of("SSL_CERT_FILE", "NODE_EXTRA_CA_CERTS");
    private static final List<String> DEFAULT_CA_FILES = List.of(
        "/etc/ssl/certs/ca-certificates.crt",
        "/etc/ssl/cert.pem",
        "/etc/pki/ca-trust/source/anchors/vercel-proxy-ca.crt"
    );

    @Value("${apishield.upstream-base-url:http://localhost:8081}")
    private String upstreamBaseUrl;

    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
            .route("products-route", r -> r.path("/api/products/**").uri(upstreamBaseUrl))
            .route("orders-route", r -> r.path("/api/orders/**").uri(upstreamBaseUrl))
            .route("payments-route", r -> r.path("/api/payments/**").uri(upstreamBaseUrl))
            .route("auth-route", r -> r.path("/api/auth/**").uri(upstreamBaseUrl))
            .build();
    }

    @Bean
    public HttpClientCustomizer upstreamCaHttpClientCustomizer() {
        List<Path> candidatePaths = resolveCandidateCaPaths();
        TrustManagerFactory mergedTmf = buildMergedTrustManagerFactory(candidatePaths);
        try {
            SslContext sslContext = SslContextBuilder.forClient()
                .trustManager(mergedTmf)
                .build();
            return httpClient -> httpClient.secure(spec -> spec.sslContext(sslContext));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build upstream SSL context", ex);
        }
    }

    static List<Path> resolveCandidateCaPaths() {
        Set<Path> candidates = new LinkedHashSet<>();
        for (String envVar : CA_ENV_VARS) {
            String value = System.getenv(envVar);
            if (value != null && !value.isBlank()) {
                candidates.add(Path.of(value.trim()));
            }
        }
        for (String defaultPath : DEFAULT_CA_FILES) {
            candidates.add(Path.of(defaultPath));
        }
        return List.copyOf(candidates);
    }

    static TrustManagerFactory buildMergedTrustManagerFactory(List<Path> extraCaPaths) {
        try {
            TrustManagerFactory defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            defaultTmf.init((KeyStore) null);

            KeyStore mergedStore = KeyStore.getInstance(KeyStore.getDefaultType());
            mergedStore.load(null, null);

            int idx = 0;
            for (TrustManager tm : defaultTmf.getTrustManagers()) {
                if (tm instanceof X509TrustManager x509Tm) {
                    for (X509Certificate cert : x509Tm.getAcceptedIssuers()) {
                        mergedStore.setCertificateEntry("jvm-default-" + idx++, cert);
                    }
                }
            }
            int jvmCount = idx;

            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            int extraLoaded = 0;
            for (Path path : extraCaPaths) {
                if (path == null || !Files.isRegularFile(path)) {
                    continue;
                }
                try (InputStream in = Files.newInputStream(path)) {
                    int fileCount = 0;
                    for (Certificate cert : cf.generateCertificates(in)) {
                        mergedStore.setCertificateEntry("extra-ca-" + idx++, cert);
                        fileCount++;
                    }
                    extraLoaded += fileCount;
                    log.info("Loaded {} CA certificate(s) from {}", fileCount, path);
                } catch (Exception ex) {
                    log.warn("Skipping unreadable CA file {}: {}", path, ex.getMessage());
                }
            }

            log.info("Initialized upstream TLS TrustManagerFactory with {} JVM default and {} extra CA certificate(s)",
                jvmCount, extraLoaded);

            TrustManagerFactory result = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            result.init(mergedStore);
            return result;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize merged TrustManagerFactory", ex);
        }
    }
}
