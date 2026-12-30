package studio.topt.agentdroid.bridge;

import okhttp3.CertificatePinner;

/**
 * Public-key pins for the certificate authorities Cloudflare documents for
 * edge certificates. Root-key pins survive normal 90-day leaf-certificate
 * renewals. The full advertised CA set is included for backup-certificate
 * failover; review this set whenever Cloudflare changes its CA partners.
 */
public final class CloudflareTlsPins {
    private static final String[] CLOUDFLARE_EDGE_CA_PINS = {
            // Google Trust Services roots R1-R4.
            "sha256/hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=",
            "sha256/Vfd95BwDeSQo+NUYxVEEIlvkOlWY2SalKK1lPhzOx78=",
            "sha256/QXnt2YHvdHR3tJYmQIr0Paosp6t/nggsEGD4QJZ3Q0g=",
            "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
            // Let's Encrypt roots X1 and X2.
            "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
            "sha256/diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=",
            // SSL.com TLS roots (RSA and ECC) 2022.
            "sha256/K89VOmb1cJAN3TK6bf4ezAbJGC1mLcG2Dh97dnwr3VQ=",
            "sha256/G/ANXI8TwJTdF+AFBM8IiIUPEv0Gf6H5LA/b9guG4yE=",
            // Sectigo public server authentication roots (RSA and ECC).
            "sha256/Douxi77vs4G+Ib/BogbTFymEYq0QSFXwSgVCaZcI09Q=",
            "sha256/sLVjNUaFYfW7n6EtgBeEpjOlcnBdNPMrZDRF36iwBdE="
    };

    public static final CertificatePinner PINNER = new CertificatePinner.Builder()
            .add("api.cloudflare.com", CLOUDFLARE_EDGE_CA_PINS)
            .add("**.workers.dev", CLOUDFLARE_EDGE_CA_PINS)
            .build();

    public static CertificatePinner forSignalHostname(String hostname) {
        if (hostname == null || hostname.trim().isEmpty()) {
            throw new IllegalArgumentException("A Cloudflare Worker hostname is required for TLS pinning.");
        }
        return new CertificatePinner.Builder()
                .add(hostname.toLowerCase(java.util.Locale.ROOT), CLOUDFLARE_EDGE_CA_PINS)
                .build();
    }

    private CloudflareTlsPins() { }
}
